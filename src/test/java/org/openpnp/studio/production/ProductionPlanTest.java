// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.production;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openpnp.studio.production.StockBook.Item;

class ProductionPlanTest {
    @TempDir Path temp;
    private final String bom = "Designator,Comment,Footprint,Quantity,Supplier Part\n"
            + "\"R1,R2\",5.1k,R0603,2,C23186\n";
    private final String cpl = "Designator,Mid X,Mid Y,Ref X,Ref Y,Layer,Rotation,Footprint,SMD\n"
            + "R1,1mm,2mm,88,44,T,90,R0603,Yes\nR2,-1,200mil,99,77,B,270,R0603,Yes\n";
    private final Item item = new Item("C23186","5.1k","R0603","A01",8,2);
    private final Map<String,Item> full = Map.of(item.id,item);

    private ProductionPlan plan(String b, String p) {
        return new ProductionPlan(new Sheet(b),new Sheet(p));
    }

    @Test void batchAndPlacementAreSeparate() {
        ProductionPlan plan = plan(bom,cpl);
        assertEquals(0,plan.errors());
        assertEquals(2,plan.points().size());
        assertEquals(1,plan.points().get(0).x);
        assertEquals(5.08,plan.points().get(1).y,1e-8);
        assertEquals(-1,plan.points().get(1).x);
        assertEquals("Bottom",plan.points().get(1).side);
        assertEquals(2,plan.match(full,5).get(0).shortage);
        assertThrows(IllegalStateException.class,() -> plan.referenceCsv(full,5,true));
        assertThrows(IllegalStateException.class,() -> plan.referenceCsv(full,4,false));
        String csv = new String(plan.referenceCsv(full,4,true),StandardCharsets.UTF_16);
        assertEquals(3,csv.lines().count());
        assertTrue(csv.contains("\"R2\",\"C23186\",\"R0603\",\"-1\",\"5.08\",\"270\",\"Bottom\""));
        assertEquals(8,item.count);
        assertThrows(IllegalArgumentException.class,() -> plan.match(full,10001));
    }

    @Test void csvForLegacyImporterHasLittleEndianMarkerAndPreservesChinese() {
        var part = new Item(item.id,item.value,"贴片0603",item.location,item.count,item.minimum);
        var plan = plan(bom.replace("R0603",part.footprint),cpl.replace("R0603",part.footprint));
        byte[] bytes = plan.referenceCsv(Map.of(part.id,part),1,true);
        assertEquals(0xff,bytes[0]&0xff);
        assertEquals(0xfe,bytes[1]&0xff);
        assertTrue(new String(bytes,StandardCharsets.UTF_16).contains("贴片0603"));
    }

    @Test void guardAgainstChangesBetweenReviewAndOutput() throws Exception {
        Path b = temp.resolve("bom.csv"), p = temp.resolve("pos.csv");
        Files.writeString(b,bom);
        Files.writeString(p,cpl);
        var plan = ProductionPlan.read(b,p);
        plan.verifyInputs();
        Files.writeString(p,cpl.replace("90","45"));
        assertThrows(IOException.class,plan::verifyInputs);
        Files.writeString(p,cpl);
        Files.delete(b);
        assertThrows(IOException.class,plan::verifyInputs);
        assertThrows(IllegalStateException.class,ProductionPlan.example()::verifyInputs);
    }

    @Test void doNotDoubleCountCaseVariantsOrMergeDifferentModels() {
        String rows = "Designator,Comment,Footprint,MPN\nR1,5.1k,r0603,ABC\nR2,5.1k,R0603,ABC";
        var plan = plan(rows,cpl);
        assertEquals(1,plan.match(full,1).size());
        assertEquals(2,plan.match(full,5).get(0).shortage);
        assertTrue(plan(rows.replace("R0603,ABC","R0603,XYZ"),cpl).errors() > 0);
        assertTrue(plan(bom,cpl.replace("Yes","DNP")).errors() > 0);
        assertThrows(IllegalArgumentException.class,() -> plan(bom,cpl.replace("Mid","Pad")));
    }

    @Test void ambiguityAndConflictsDoNotClaimStock() {
        Item invalid = new Item("C23186","5.1k","0603","B",9,1);
        var conflict = plan(bom,cpl).match(Map.of(invalid.id,invalid),1).get(0);
        assertEquals("封装冲突",conflict.status);
        assertNull(conflict.item);
        var unknown = plan(bom.replace("C23186",""),cpl);
        assertSame(item,unknown.match(full,1).get(0).item);
        var other = new Item("LOCAL1","5.1k","R0603","F01",10,0);
        assertNull(unknown.match(Map.of(item.id,item,other.id,other),1).get(0).item);
        var doubleUse = plan(bom.replace("\"R1,R2\",5.1k,R0603,2","R1,5.1k,R0603,1")
                + "R2,5.1k,R0603,1,\n",cpl);
        assertNull(doubleUse.match(full,1).get(1).item);
        assertThrows(IllegalStateException.class,() -> doubleUse.referenceCsv(full,1,true));
    }

    @Test void mistakesBlockOutput() {
        for (String source : List.of(cpl.replace("R2","R1"),cpl.replace("R2","R3"),
                cpl.replace(",B,",",unknown,"),cpl.replace("200mil","Infinity"),cpl.replace("1mm","1in"),
                cpl.replace("90,","NaN,"),cpl.replace("R0603","0805"),cpl.replace("-1,200mil,99,77,B","1,2,99,77,T"),
                cpl.split("R2,")[0])) {
            var bad = plan(bom,source);
            assertTrue(bad.errors() > 0,source);
            assertThrows(IllegalStateException.class,() -> bad.referenceCsv(full,1,true));
        }
        for (String b : List.of(bom.replace("R1,R2","R1,R1"),bom.replace(",2,C",",1,C"),
                bom.replace("R1,R2","R1-R2"),bom.replace("5.1k","<html>"))) {
            assertTrue(plan(b,cpl).errors() > 0);
        }
    }

    @Test void mismatchedValuesBlockBothFiles() {
        String pos = "Ref,Val,Package,PosX,PosY,Rot,Side\nR1,5.1k,R0603,0,1,-45,top\nR2,10k,R0603,0,2,0,bottom";
        var bad = plan(bom,pos);
        assertEquals(1,bad.errors());
        assertThrows(IllegalStateException.class,() -> bad.shopping(full,1));
        assertThrows(IllegalStateException.class,() -> bad.referenceCsv(full,1,true));
    }

    @Test void throughHoleAndDnpStayOutOfCoordinates() {
        var plan = plan(bom.replace("Supplier Part","Supplier Part,DNP").replace("C23186","C23186,0")
                + "U3,IC,TSSOP,1,,1\n",cpl.replace("270,R0603,Yes","270,R0603,No"));
        assertEquals(0,plan.errors());
        assertEquals(1,plan.manualCount());
        assertEquals(1,plan.points().size());
        assertEquals(2,plan.match(full,1).get(0).need);
        assertFalse(new String(plan.referenceCsv(full,1,true),StandardCharsets.UTF_16).contains("R2"));
        assertTrue(plan.findings().stream().anyMatch(s -> s.contains("U3")));
    }

    @Test void chineseLegacyCsvAndKiCad() throws Exception {
        Path b = temp.resolve("bom.csv"), p = temp.resolve("pos.csv");
        Files.writeString(b,"位号;规格;封装;数量;立创编号\nR1;电阻;R0603;1;C23186",Charset.forName("GB18030"));
        Files.writeString(p,"\ufeffRef,Val,Package,PosX,PosY,Rot,Side\nR1,电阻,R0603,0,1,-45,top");
        var plan = ProductionPlan.read(b,p);
        assertEquals(0,plan.errors());
        assertEquals("电阻",plan.match(full,1).get(0).part.value);
        assertEquals(-45,plan.points().get(0).angle);
    }

    @Test void rejectBadTablesAndMismatchedUnits() {
        for (String bad : List.of("","A,B\n1","A,A\n1,2","A,B\n\"1,2","A,B\n\"x\"bad,2")) {
            assertThrows(IllegalArgumentException.class,() -> new Sheet(bad));
        }
        assertThrows(IllegalArgumentException.class,() -> plan(bom,cpl.replace("Mid X","Pad X")));
        assertThrows(IllegalArgumentException.class,() -> plan(bom,cpl.replace("Layer","Other")));
        assertTrue(plan(bom,cpl.replace("Mid X","X(mm)").replace("Mid Y","Y(mm)")).errors() > 0);
        assertEquals("1\"2",new Sheet("A,B\n\"1\"\"2\",z").rows.get(0).get(0));
        assertThrows(IllegalArgumentException.class,() -> new Sheet("a,b\n1,"+"x".repeat(8193)));
    }

    @Test void examplesAndSpreadsheetSafeShortages() throws Exception {
        var example = ProductionPlan.example();
        assertEquals(0,example.errors());
        assertEquals(2,example.manualCount());
        assertEquals(6,example.points().size());
        assertEquals(4,example.match(Map.of(),2).size());
        assertThrows(IllegalStateException.class,() -> example.shopping(Map.of(),2));
        var plan = plan(bom.replace("5.1k","=1+2"),cpl);
        String file = new String(plan.shopping(Map.of(),4),StandardCharsets.UTF_8);
        assertTrue(file.contains("\"'=1+2\""));
        assertTrue(file.contains("\"8\",\"0\",\"8\""));
    }

    @Test void persistAndRefuseStaleOrCorruptInventory() throws Exception {
        StockBook original = new StockBook(temp);
        StockBook second = new StockBook(temp);
        original.change(null,item);
        assertThrows(IOException.class,() -> second.change(null,item));
        assertTrue(second.items().isEmpty());
        second.reload();
        second.verify();
        assertEquals(8,second.items().get(item.id).count);
        var restored = new StockBook(temp);
        assertEquals("A01",restored.items().get(item.id).location);
        assertThrows(IllegalArgumentException.class,() -> restored.change(null,item));
        restored.change(item.id,new Item(item.id,item.value,item.footprint,"B02",3,3));
        assertTrue(new StockBook(temp).items().get(item.id).low());
        restored.change(item.id,null);
        assertTrue(new StockBook(temp).items().isEmpty());
        Path file = temp.resolve("studio-stock-v1.tsv");
        Files.writeString(file,"corrupted");
        assertThrows(IOException.class,() -> new StockBook(temp));
        assertThrows(IOException.class,() -> restored.change(null,item));
        assertEquals("corrupted",Files.readString(file));
    }

    @Test void scanAndValidate() {
        assertEquals(item.id,StockBook.scan("id:c23186; quantity:24"));
        assertThrows(IllegalArgumentException.class,() -> StockBook.scan("C23186,C1234"));
        assertThrows(IllegalArgumentException.class,() -> StockBook.scan("ABC23186"));
        assertThrows(IllegalArgumentException.class,() -> new Item("C1","a","b","c",-1,0));
        assertThrows(IllegalArgumentException.class,() -> new Item("C1","a","b","c\nd",1,0));
    }

    @Test void catalogRequiresExactCodeAndSafeDatasheetLink() throws Exception {
        String json = "{\"code\":200,\"result\":{\"productList\":[{\"code\":\"C231860\"},"
                + "{\"code\":\"C23186\",\"standard\":\"0603\",\"stockNumber\":\"110\","
                + "\"priceList\":[{\"startNumber\":100,\"price\":0.0082}],"
                + "\"pdfFileUrl\":\"/upload/public/test.pdf\"}]}}";
        var p = Catalog.parse("C23186",json);
        assertTrue(p.summary().contains("0.0082"));
        assertTrue(p.summary().contains("0603"));
        assertEquals("atta.szlcsc.com",p.datasheet().getHost());
        assertNull(Catalog.parse("C23186",json.replace("/upload/public/test.pdf","https://other.invalid/")).datasheet());
        assertThrows(IOException.class,() -> Catalog.parse("C1234",json));
        assertThrows(IOException.class,() -> Catalog.parse("C23186","oops"));
        assertThrows(IllegalArgumentException.class,() -> Catalog.id("C23186&extra=yes"));
    }
}
