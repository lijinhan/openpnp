// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.production;

import static org.openpnp.studio.production.Sheet.at;
import static org.openpnp.studio.production.StockBook.text;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openpnp.studio.production.StockBook.Item;

/** All geometry is in board-local millimetres. There is no machine transform here. */
public final class ProductionPlan {
    private static final Pattern NUMBER = Pattern.compile("([+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+))\\s*(mm|mil|°|deg)?");
    private static final int MAX_POINTS = 20000;
    private final Map<String,Demand> parts = new LinkedHashMap<>();
    private final Map<String,Demand> byRef = new LinkedHashMap<>();
    private final Set<String> excluded = new HashSet<>();
    private final Set<String> manual = new HashSet<>();
    private final List<Point> points = new ArrayList<>();
    private final List<String> findings = new ArrayList<>();
    private final List<Source> inputs;
    private boolean practice;
    private int errors;

    private static final class Source {
        final Path path;
        final byte[] bytes;
        Source(Path path) throws IOException {
            this.path = path;
            bytes = Sheet.read(path);
        }
    }

    public void verifyInputs() throws IOException {
        if (inputs.isEmpty()) {
            throw new IllegalStateException("请先导入自己的 BOM 和坐标文件。");
        }
        for (Source source : inputs) {
            if (!Arrays.equals(source.bytes,Sheet.read(source.path))) {
                throw new IOException("文件内容已更改，请返回导入页重新核对。");
            }
        }
    }

    public static final class Demand {
        public final String code, value, footprint;
        public final List<String> refs = new ArrayList<>();
        private Demand(String code, String value, String footprint) {
            this.code = code;
            this.value = value;
            this.footprint = footprint;
        }
    }

    public static final class Point {
        public final String ref, side;
        public final double x, y, angle;
        public final Demand demand;
        private Point(String ref, String side, double x, double y, double angle, Demand demand) {
            this.ref = ref;
            this.side = side;
            this.x = x;
            this.y = y;
            this.angle = angle;
            this.demand = demand;
        }
    }

    public static final class Line {
        public final Demand part;
        public final Item item;
        public final String status;
        public final int need, shortage;
        private Line(Demand d, Item match, int boards, String issue) {
            part = d;
            item = match;
            need = d.refs.size() * boards;
            shortage = Math.max(0, need - (match == null ? 0 : match.count));
            status = issue != null ? issue : shortage > 0 ? "缺料" : match.location.isEmpty() ? "待分配库位" : "可复用";
        }
    }

    public static ProductionPlan read(Path bom, Path coordinates) throws IOException {
        Source b = new Source(bom), c = new Source(coordinates);
        return new ProductionPlan(Sheet.decode(b.bytes),Sheet.decode(c.bytes),List.of(b,c));
    }

    public static ProductionPlan example() throws IOException {
        ProductionPlan example = new ProductionPlan(example("bom"),example("cpl"));
        example.practice = true;
        return example;
    }

    private static Sheet example(String name) throws IOException {
        try (var input = ProductionPlan.class.getResourceAsStream("sample-" + name + ".csv")) {
            if (input == null) {
                throw new IOException("缺少示例文件。");
            }
            return new Sheet(new String(input.readAllBytes(),StandardCharsets.UTF_8));
        }
    }

    ProductionPlan(Sheet bom, Sheet coordinates) {
        this(bom,coordinates,List.of());
    }

    private ProductionPlan(Sheet bom, Sheet coordinates, List<Source> inputs) {
        this.inputs = inputs;
        readBom(bom);
        readPoints(coordinates);
    }

    private void problem(String message) {
        findings.add("阻断  ·  " + message);
        errors++;
    }

    private void note(String message) {
        findings.add("核对  ·  " + message);
    }

    private static String reference(String s) {
        String ref = s.toUpperCase(Locale.ROOT);
        if (!ref.matches("[A-Z][A-Z0-9_.-]{0,47}") || ref.matches("[A-Z]+[0-9]+-[A-Z]*[0-9]+")) {
            throw new IllegalArgumentException("位号无效，请展开位号范围并检查空白。");
        }
        return ref;
    }

    private static boolean omitted(String raw) {
        return "dnp".equalsIgnoreCase(raw) || "dnt".equalsIgnoreCase(raw) || "不贴".equals(raw) || yes(raw);
    }

    private static boolean yes(String raw) {
        switch (raw.toLowerCase(Locale.ROOT)) {
            case "y": case "yes": case "是": case "true": case "1": return true;
            case "n": case "no": case "否": case "false": case "0": case "": return false;
            default: throw new IllegalArgumentException("无法识别是否贴装的标记。");
        }
    }

    private static int refs(Sheet sheet) {
        return sheet.require("Designator","References","Reference","Ref","RefDes","位号","元件位号");
    }

    private static int pkg(Sheet sheet) {
        return sheet.find("Footprint","Package","Package Name","封装","封装名称");
    }

    private static int code(Sheet sheet) {
        return sheet.find("Supplier Part","Supplier Part Number","LCSC Part #","LCSC Part","LCSC",
                "LCSC Part Number","LCSC Code","立创编号","立创商城编号","供应商编号","供应商料号","元件编号","物料编号","物料编码","商品编号");
    }

    private static int skip(Sheet sheet) {
        return sheet.find("DNP","DNT","Do not populate","不贴","不贴装");
    }

    private void readBom(Sheet bom) {
        int ref = refs(bom), footprint = pkg(bom), code = code(bom), dnp = skip(bom);
        int qty = bom.find("Qty","Quantity","Qnty","数量","用量");
        int value = bom.find("Value","Val","值","参数","阻值");
        int model = bom.find("Comment","Name","名称","规格","描述","Manufacturer Part","MPN","型号");
        int mpn = bom.find("Manufacturer Part","Manufacturer Part Number","MPN","制造商编号","制造商料号");
        Map<String,String> models = new HashMap<>();
        Set<String> seen = new HashSet<>();
        int line = 1;
        for (List<String> row : bom.rows) {
            line++;
            try {
                String[] ids = row.get(ref).split("[,，;；、\\s]+",-1);
                if (ids.length + seen.size() > MAX_POINTS) {
                    throw new IllegalArgumentException("位号总数超过 20000。");
                }
                if (qty >= 0 && !Integer.toString(ids.length).equals(at(row,qty))) {
                    problem("BOM 第 " + line + " 行数量与位号数不一致");
                }
                boolean omit = omitted(at(row,dnp));
                String id = text(at(row,code)).toUpperCase(Locale.ROOT);
                String spec = text(at(row,value).isEmpty() ? at(row,model) : at(row,value));
                String fp = text(at(row,footprint));
                if (!omit && (fp.isBlank() || (id.isEmpty() && spec.isEmpty())
                        || (!id.isEmpty() && !id.matches("[A-Z0-9][A-Z0-9_.-]{0,47}")))) {
                    throw new IllegalArgumentException("缺少封装、规格或有效的物料编号。");
                }
                String key = id.isEmpty() ? "@" + fp.toUpperCase(Locale.ROOT) + "\t" + spec : id;
                if (!omit && mpn >= 0) {
                    String modelId = text(at(row,mpn));
                    String old = models.putIfAbsent(key,modelId);
                    if (old != null && !old.equals(modelId)) {
                        problem("BOM 第 " + line + " 行制造商料号冲突，请用不同物料编号区分");
                    }
                }
                for (String token : ids) {
                    String name = reference(token);
                    if (!seen.add(name)) {
                        problem(name + " 在 BOM 重复");
                        continue;
                    }
                    if (omit) {
                        excluded.add(name);
                        note(name + " 已按 BOM 排除（DNP）");
                        continue;
                    }
                    Demand d = parts.computeIfAbsent(key,k -> new Demand(id,spec,fp));
                    if (!d.footprint.equalsIgnoreCase(fp) || !d.value.equals(spec)) {
                        problem(name + " 与同编号物料的封装或规格冲突");
                    }
                    d.refs.add(name);
                    byRef.put(name,d);
                    if (name.matches("(D|LED|U|Q|IC|J|CP|BT)[0-9].*")) {
                        note(name + " 请核对极性或 1 脚方向");
                    }
                }
            }
            catch (IllegalArgumentException bad) {
                problem("BOM 第 " + line + " 行 · " + bad.getMessage());
            }
        }
    }

    private static double number(String raw, boolean rotation, String headerUnit) {
        Matcher m = NUMBER.matcher(raw.toLowerCase(Locale.ROOT));
        if (!m.matches() || raw.length() > 32) {
            throw new IllegalArgumentException("坐标或转角无效，仅接受十进制毫米、mil 或度。");
        }
        String unit = m.group(2) == null ? headerUnit : m.group(2);
        if ((!headerUnit.isEmpty() && !unit.equals(headerUnit))
                || (!unit.isEmpty() && rotation != (unit.equals("°") || unit.equals("deg")))) {
            throw new IllegalArgumentException("数值单位与列不符。");
        }
        BigDecimal n = new BigDecimal(m.group(1));
        double v = ("mil".equals(unit) ? n.multiply(new BigDecimal("0.0254")) : n).doubleValue();
        if (Math.abs(v) > (rotation ? 360 : 10000)) {
            throw new IllegalArgumentException("数值超出导入范围，请确认单位。");
        }
        return v == 0 ? 0 : v;
    }

    private static String layer(String raw) {
        switch (raw.toLowerCase(Locale.ROOT)) {
            case "t": case "top": case "toplayer": case "top layer": case "front": case "f.cu":
            case "顶层": case "正面": return "Top";
            case "b": case "bottom": case "bottomlayer": case "bottom layer": case "back": case "b.cu":
            case "底层": case "反面": return "Bottom";
            default: throw new IllegalArgumentException("板面不明，请标注 Top 或 Bottom。");
        }
    }

    private void readPoints(Sheet cpl) {
        int ref = refs(cpl), foot = pkg(cpl), code = code(cpl), dnp = skip(cpl);
        int x = -1, y = -1;
        String unit = "";
        // Never combine a centroid X with a reference/pad Y.
        for (String prefix : List.of("Mid","Center","Pos","中心","坐标","")) {
            for (String suffix : List.of("","(mm)","(mil)")) {
                x = cpl.find(prefix + "X" + suffix);
                y = cpl.find(prefix + "Y" + suffix);
                if (x >= 0 || y >= 0) {
                    unit = suffix.replace("(","").replace(")","");
                    break;
                }
            }
            if (x >= 0 || y >= 0) {
                break;
            }
        }
        if (x < 0 || y < 0) {
            throw new IllegalArgumentException("请提供成对的 Mid X / Mid Y、PosX / PosY 或 X / Y 坐标列。");
        }
        int rot = cpl.require("Rotation","Rot","Rotate","Angle","角度","旋转","旋转角度");
        int side = cpl.require("Layer","Side","层","板面","所在层");
        int smd = cpl.find("SMD","SMT","贴片");
        int value = cpl.find("Value","Val","值","参数","阻值");
        Set<String> seen = new HashSet<>();
        Map<String,String> occupied = new HashMap<>();
        int line = 1;
        for (List<String> row : cpl.rows) {
            line++;
            try {
                String id = reference(row.get(ref));
                if (!seen.add(id)) {
                    problem(id + " 在坐标文件重复");
                    continue;
                }
                if (excluded.contains(id)) {
                    continue;
                }
                Demand d = byRef.get(id);
                if (d == null || omitted(at(row,dnp))) {
                    problem(id + " 缺少 BOM 记录或两表贴装标记冲突");
                    continue;
                }
                if (foot >= 0 && !d.footprint.equalsIgnoreCase(at(row,foot))) {
                    problem(id + " 两表封装不一致");
                }
                if (!at(row,code).isEmpty() && !d.code.equalsIgnoreCase(at(row,code))) {
                    problem(id + " 两表物料编号不一致");
                }
                if (!at(row,value).isEmpty() && !d.value.isEmpty() && !at(row,value).equals(d.value)) {
                    problem(id + " 两表元件值不一致，请核对规格与单位");
                }
                if (smd >= 0 && !yes(at(row,smd))) {
                    manual.add(id);
                    note(id + " 非贴片或贴片标记为空，计入备料，仅人工装配");
                    continue;
                }
                if (smd < 0) {
                    note(id + " 缺少 SMD 标记，需确认可贴装");
                }
                Point p = new Point(id,layer(row.get(side)),number(row.get(x),false,unit),
                        number(row.get(y),false,unit),number(row.get(rot),true,""),d);
                String old = occupied.put(p.side + "/" + p.x + "/" + p.y,id);
                if (old != null) {
                    problem(id + " 和 " + old + " 同面中心重合");
                }
                if (p.side.equals("Bottom") || p.x < 0 || p.y < 0) {
                    note(id + " 请核对基准原点和底面镜像");
                }
                if (id.matches("(FID|REF)[0-9].*") || id.equals("FID") || id.equals("REF")) {
                    problem(id + " 会被原导入器当作基准点，请单独处理");
                }
                points.add(p);
            }
            catch (IllegalArgumentException bad) {
                problem("坐标第 " + line + " 行 · " + bad.getMessage());
            }
        }
        for (String name : byRef.keySet()) {
            if (!seen.contains(name)) {
                problem(name + " 缺少坐标");
            }
        }
        if (points.isEmpty()) {
            problem("没有可交给单板导入器的贴片位号");
        }
    }

    public List<Point> points() {
        return List.copyOf(points);
    }

    public int manualCount() {
        return manual.size();
    }

    public int errors() {
        return errors;
    }

    public List<String> findings() {
        return List.copyOf(findings);
    }

    public List<Line> match(Map<String,Item> stock, int boards) {
        if (boards < 1 || boards > 10000) {
            throw new IllegalArgumentException("请设置 1 至 10000 块。");
        }
        Map<String,List<Item>> index = new HashMap<>();
        for (Item item : stock.values()) {
            String key = item.footprint.toUpperCase(Locale.ROOT) + "\t" + item.value;
            index.computeIfAbsent(key,k -> new ArrayList<>()).add(item);
        }
        List<Line> result = new ArrayList<>();
        for (Demand part : parts.values()) {
            Item match = stock.get(part.code);
            String issue = null;
            if (part.code.isEmpty()) {
                var candidates = index.getOrDefault(part.footprint.toUpperCase(Locale.ROOT) + "\t" + part.value,List.of());
                if (candidates.size() != 1 || parts.containsKey(candidates.get(0).id)) {
                    issue = candidates.isEmpty() ? "未匹配" : "匹配不唯一";
                }
                else {
                    match = candidates.get(0);
                    issue = "按规格匹配，需确认";
                }
            }
            else if (match == null) {
                issue = "未入库";
            }
            else if (!match.footprint.equalsIgnoreCase(part.footprint)) {
                match = null;
                issue = "封装冲突";
            }
            else if (!part.value.isEmpty() && !match.value.equals(part.value)) {
                issue = "规格不同，需确认";
            }
            result.add(new Line(part,match,boards,issue));
        }
        return List.copyOf(result);
    }

    public byte[] shopping(Map<String,Item> stock, int boards) {
        if (practice || errors > 0) {
            throw new IllegalStateException("请使用自己的文件并解决阻断项。");
        }
        StringBuilder out = new StringBuilder("\ufeff物料编号,规格,封装,需求,可用,缺口,状态,位号\r\n");
        for (Line l : match(stock,boards)) {
            if (l.shortage > 0) {
                Sheet.line(out,l.item == null ? l.part.code : l.item.id,l.part.value,l.part.footprint,
                        ""+l.need,""+(l.need-l.shortage),""+l.shortage,l.status,String.join(" ",l.part.refs));
            }
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    public byte[] referenceCsv(Map<String,Item> stock, int boards, boolean confirmed) {
        if (practice || !confirmed || errors > 0) {
            throw new IllegalStateException("请解决阻断项并确认贴装方向和物料。");
        }
        Map<Demand,Item> selected = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (Line l : match(stock,boards)) {
            if (l.item == null || l.shortage > 0 || l.item.location.isBlank()) {
                throw new IllegalStateException("请先核对封装并补齐物料和库位。");
            }
            String id = l.part.footprint.toUpperCase(Locale.ROOT) + "-" + l.item.id;
            if (!ids.add(id)) {
                throw new IllegalStateException("导入器生成的元件编号重复，请调整物料编号或封装。");
            }
            selected.put(l.part,l.item);
        }
        // ReferenceCsvImporter identifies parts as Footprint-Value and recognizes only the FF FE UTF-16 BOM.
        StringBuilder out = new StringBuilder("Designator,Value,Footprint,X,Y,Rotation,Layer\r\n");
        for (Point p : points) {
            if (p.demand.footprint.matches("^[=+@-].*")) {
                throw new IllegalStateException("封装名称不能以公式符号开头。");
            }
            Sheet.line(out,p.ref,selected.get(p.demand).id,p.demand.footprint,
                    decimal(p.x),decimal(p.y),decimal(p.angle),p.side);
        }
        return ("\ufeff" + out).getBytes(StandardCharsets.UTF_16LE);
    }

    private static String decimal(double n) {
        return BigDecimal.valueOf(n).stripTrailingZeros().toPlainString();
    }
}
