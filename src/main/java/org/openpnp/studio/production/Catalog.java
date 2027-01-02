// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.production;

import com.google.gson.Gson;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

/** Explicit opt-in lookup. No redirects, customer fields or inventory uploads. */
public final class Catalog {
    private Catalog() {
    }

    public static final class Product {
        private String code, name, model, brandName, standard, stockNumber, stockUnit, pdfFileUrl;
        private Tier[] priceList;

        public String summary() {
            StringBuilder result = new StringBuilder(code + "    " + clean(brandName) + "    " + clean(model)
                    + "\n" + clean(name) + "    商城封装 " + clean(standard)
                    + "\n商城库存 " + clean(stockNumber) + clean(stockUnit) + "    与本地余量分开记录\n");
            int shown = 0;
            if (priceList != null) {
                for (Tier t : priceList) {
                    if (t != null && t.startNumber > 0 && t.price != null && t.price.signum() >= 0
                            && t.price.scale() >= 0 && t.price.scale() <= 12 && t.price.precision() <= 20) {
                        result.append("\n").append(t.startNumber).append(" 起     ¥ ").append(t.price.toPlainString());
                        if (++shown == 10) {
                            break;
                        }
                    }
                }
            }
            return result.append(shown == 0 ? "暂无报价" : "\n人民币参考单价，以商城结算为准。").toString();
        }

        public URI datasheet() {
            if (pdfFileUrl != null && pdfFileUrl.matches("/upload/[a-zA-Z0-9_./-]+\\.[Pp][Dd][Ff]")
                    && !pdfFileUrl.contains("..")) {
                return URI.create("https://atta.szlcsc.com" + pdfFileUrl);
            }
            return null;
        }

        private String clean(String value) {
            return value == null || value.isBlank() ? "—" : StockBook.text(value);
        }
    }

    private static final class Tier {
        int startNumber;
        BigDecimal price;
    }

    private static final class Reply {
        int code;
        Results result;
    }

    private static final class Results {
        Product[] productList;
    }

    public static String id(String raw) {
        String value = raw.strip().toUpperCase(Locale.ROOT);
        if (!value.matches("C[1-9][0-9]{1,10}")) {
            throw new IllegalArgumentException("请输入立创编号，例如 C23186。");
        }
        return value;
    }

    static Product parse(String code, String response) throws IOException {
        try {
            Reply reply = new Gson().fromJson(response,Reply.class);
            if (reply != null && reply.code == 200 && reply.result != null && reply.result.productList != null) {
                for (Product item : reply.result.productList) {
                    if (item != null && id(code).equals(item.code)) {
                        item.summary();
                        return item;
                    }
                }
            }
        }
        catch (RuntimeException malformed) {
            throw new IOException("商城返回的数据格式有变化，请在浏览器中核对。",malformed);
        }
        throw new IOException("未找到完全一致的立创编号，请在商城核对。");
    }

    public static Product lookup(String raw) throws IOException {
        String code = id(raw);
        HttpsURLConnection conn = (HttpsURLConnection) URI.create(
                "https://pro.lceda.cn/api/eda/product/search?keyword=" + code).toURL().openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setUseCaches(false);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(8000);
        try {
            if (conn.getResponseCode() != 200) {
                throw new IOException("商城请求未成功，HTTP " + conn.getResponseCode());
            }
            try (var in = conn.getInputStream()) {
                byte[] data = in.readNBytes(1048577);
                if (data.length > 1048576) {
                    throw new IOException("商城返回内容过大。");
                }
                return parse(code,new String(data,StandardCharsets.UTF_8));
            }
        }
        finally {
            conn.disconnect();
        }
    }
}
