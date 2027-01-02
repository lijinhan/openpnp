// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;
import javax.imageio.ImageIO;

/** Deterministic lab fixtures. Never mix this directory with field data. */
public final class FixtureBuilder {
    private static BufferedImage patch(int x0, int seed) {
        BufferedImage image = new BufferedImage(640,120,BufferedImage.TYPE_INT_RGB);
        Random noise = new Random(seed);
        for (int y=40;y<80;y++) {
            for (int x=x0-20;x<x0+20;x++) {
                image.setRGB(x,y,noise.nextInt(256)*0x10101);
            }
        }
        return image;
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createDirectory(Path.of(args[0]));
        PickSession data = PickPractice.sample(PickPractice.Case.COMPLETE);
        String key = new PickProfile(data.profile).key;
        Files.writeString(dir.resolve("setup.txt"),data.profile);
        Files.writeString(dir.resolve("DEMO.txt"),"合成图像，不具备实机标定效力。");
        StringBuilder labels = new StringBuilder(PickBench.LABELS+"\n");
        for (int i=0;i<120;i++) {
            String id = "scene"+i;
            int shift = (i*7)%31-15;
            double angle = -6+((i*13)%49)*.25;
            var image = PickPractice.image(shift,i>=100,angle,1.6,.8);
            ImageIO.write(image,"png",dir.resolve(id+".png").toFile());
            labels.append(key+","+id+","+(i>=100 ? "BLOCK,,," : "OK,"+(492+shift)+",387,"+angle)+"\n");
        }
        Files.writeString(dir.resolve("labels.csv"),labels);
        StringBuilder pairs = new StringBuilder(PairTracker.HEADER+"\n");
        double[] scale = {.014,.012,.013,.0132};
        String[] planes = {"A","B","CHECK","TARGET"}, z = {"10","12","11",""};
        for (int i=0;i<12;i++) {
            int shift = 265+7*i;
            int plane = i/3;
            String id = "p"+i;
            ImageIO.write(patch(500,i),"png",dir.resolve(id+"-a.png").toFile());
            ImageIO.write(patch(500-shift,i),"png",dir.resolve(id+"-b.png").toFile());
            pairs.append(String.format(Locale.ROOT,"%s,%s,%s,%s,%.6f,500,60%n",key,id,
                    planes[plane],z[plane],scale[plane]*shift));
        }
        Files.writeString(dir.resolve("pairs.csv"),pairs);
    }
}
