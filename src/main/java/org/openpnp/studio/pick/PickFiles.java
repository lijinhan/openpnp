// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** UTF-8 input, no spreadsheet expressions, no archive extraction or in-place writes. */
public final class PickFiles {
    private PickFiles() {
    }

    private static byte[] bytes(Path file, int limit) throws IOException {
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("缺少普通文件 "+file.getFileName());
        }
        try (var in=Files.newInputStream(file)) {
            byte[] data=in.readNBytes(limit+1);
            if (data.length>limit) {
                throw new IOException("文件过大 "+file.getFileName());
            }
            return data;
        }
    }

    static String text(Path dir,String name) throws IOException {
        String s=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes(dir.resolve(name),262144))).toString();
        return s.startsWith("\ufeff") ? s.substring(1) : s;
    }

    public static BufferedImage readImage(Path file) throws IOException {
        byte[] data=bytes(file,16*1024*1024);
        try (var stream=new MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(data))) {
            var readers=ImageIO.getImageReaders(stream);
            if (readers.hasNext()) {
                var reader=readers.next();
                try {
                    String type=reader.getFormatName().toLowerCase(Locale.ROOT);
                    if (type.equals("png") || type.equals("jpeg")) {
                        reader.setInput(stream,true,true);
                        PickVision.checkSize(reader.getWidth(0),reader.getHeight(0));
                        return reader.read(0);
                    }
                }
                finally {
                    reader.dispose();
                }
            }
        }
        throw new IOException("只能读取 PNG 或 JPEG 原图。");
    }

    public static List<BufferedImage> images(List<Path> paths) throws IOException {
        if (paths.size()!=1 && paths.size()!=3) {
            throw new IOException("请选择一张预览照片或三张连续照片。");
        }
        List<BufferedImage> images=new ArrayList<>();
        for (Path file : paths) {
            images.add(readImage(file));
        }
        return images;
    }

    public static PickSession load(Path dir) throws IOException {
        List<Path> paths=new ArrayList<>();
        for (int i=1; i<=3; i++) {
            Path file=dir.resolve("top-"+i+".png");
            if (Files.exists(file)) {
                if (i!=paths.size()+1) {
                    throw new IOException("图像序号不连续。");
                }
                paths.add(file);
            }
        }
        return new PickSession(text(dir,"setup.txt"),text(dir,"height.csv"),text(dir,"trials.csv"),
                "目录回放",paths.isEmpty() ? List.of() : images(paths),Files.exists(dir.resolve("DEMO.txt")));
    }

    private static void write(Path dir,String name,String data) throws IOException {
        Files.writeString(dir.resolve(name),data,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
    }

    public static Path save(Path parent,PickSession run) throws IOException {
        Path dir=Files.createTempDirectory(parent,run.practice ? "DEMO-pick-" : "pick-");
        if (run.practice) {
            write(dir,"DEMO.txt","练习数据，不得用于设备。");
        }
        write(dir,"setup.txt",run.profile);
        write(dir,"height.csv",run.height);
        write(dir,"trials.csv",run.trials);
        int i=0;
        for (BufferedImage image : run.frames) {
            try (var out=Files.newOutputStream(dir.resolve("top-"+(++i)+".png"),StandardOpenOption.CREATE_NEW)) {
                if (!ImageIO.write(image,"png",out)) {
                    throw new IOException("无法保存图像。");
                }
            }
        }
        PickSession.Result result=run.evaluate();
        write(dir,"report.txt","LumenPnP · 取料分析 1\n"+java.time.Instant.now()+"\n"+result.title+"\n"+result.report+"\n");
        return dir;
    }
}
