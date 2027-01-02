// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;
import javax.imageio.ImageIO;

/** Independent synthetic 0402 targets. The oracle uses a known crop only for the binary-moment comparison. */
public final class MicroBench {
    private static final double SX=.01302083, SY=.01308901;
    private static final int W=768,H=720;

    private static BufferedImage draw(int n,double x,double y,double angle,int fault,boolean reflective) {
        BufferedImage img=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        var g=img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(223,223,223));
        g.fillRect(0,0,W,H);
        g.translate(x,y);
        g.scale(1/SX,1/SY);
        g.setColor(new Color(47,47,47));
        if (fault!=4) {
            for (int h : new int[]{-2,2}) {
                g.fill(new java.awt.geom.Ellipse2D.Double(h-.75,-4.25,1.5,1.5));
            }
        }
        for (int i=-2;i<=2;i++) {
            if (fault==1 && i==0) {
                continue;
            }
            var saved=g.getTransform();
            g.translate(i*2,0);
            g.rotate(-Math.toRadians(angle));
            double len=i==0 && fault==2 ? 1.6 : 1;
            int body=30+n%30;
            g.setColor(new Color(body,body,body));
            g.fill(new Rectangle2D.Double(-len/2,-.25,len,.5));
            int cap=reflective ? 155+n%28 : 80+n%37;
            g.setColor(new Color(cap,cap,cap));
            g.fill(new Rectangle2D.Double(-len/2,-.25,.13,.50));
            g.setColor(reflective ? new Color(175,175,175) : new Color(68,68,68));
            g.fill(new Rectangle2D.Double(len/2-.13,-.25,.13,.50));
            if (i==0 && fault==3) {
                g.setColor(Color.WHITE);
                g.fill(new Rectangle2D.Double(-.07,-.34,.14,.68));
            }
            g.setTransform(saved);
        }
        g.dispose();
        return img;
    }

    private static double[] moments(BufferedImage image,double x,double y,int cut) {
        double u=0,v=0,xx=0,yy=0,xy=0;
        int count=0;
        for (int i=(int)x-54;i<=(int)x+54;i++) {
            for (int j=(int)y-54;j<=(int)y+54;j++) {
                if ((image.getRGB(i,j)&255)<=cut) {
                    double dx=(i+.5-x)*SX, dy=(y-j-.5)*SY;
                    u+=dx;
                    v+=dy;
                    xx+=dx*dx;
                    xy+=dx*dy;
                    yy+=dy*dy;
                    count++;
                }
            }
        }
        u/=count;
        v/=count;
        double angle=Math.toDegrees(Math.atan2(2*(xy/count-u*v),xx/count-u*u-yy/count+v*v))/2;
        return new double[]{Math.hypot(u,v),angle};
    }

    public static void main(String[] args) throws Exception {
        if (args.length<1 || args.length>2 || (args.length==2 && !args[1].equals("reflective"))) {
            throw new IllegalArgumentException("MicroBench directory [reflective]");
        }
        boolean reflective=args.length==2;
        Path dir=Files.createDirectory(Path.of(args[0]));
        String profile=PickPractice.sample(PickPractice.Case.MICRO).profile
                .replace("X=0.0132","X="+SX).replace("Y=0.0132","Y="+SY);
        PickProfile p=new PickProfile(profile);
        Files.writeString(dir.resolve("setup.txt"),profile);
        Files.writeString(dir.resolve("DEMO.txt"),"0402 合成图像，不可用于实机标定。");
        var labels=new StringBuilder(PickBench.LABELS+"\n");
        var metrics=new StringBuilder("id,binaryMm,refinedMm,binaryDeg,refinedDeg\n");
        var random=new Random(reflective ? 983172 : 410402);
        double span=reflective ? 36 : 32;
        int detected=0;
        for (int n=0;n<140;n++) {
            String id="micro"+n;
            int fault=n<100 ? 0 : 1+(n-100)/10;
            double x=W*.5+random.nextDouble()*span-span/2,y=H*.5+random.nextDouble()*span-span/2;
            double angle=random.nextDouble()*180-90;
            BufferedImage img=draw(n,x,y,angle,fault,reflective);
            ImageIO.write(img,"png",dir.resolve(id+".png").toFile());
            labels.append(p.key+","+id+","+(fault==0 ? "OK,"+x+","+y+","+angle : "BLOCK,,,")+"\n");
            if (fault!=0) {
                continue;
            }
            try {
                var r=PickVision.locate(img,p);
                double[] base=moments(img,x,y,r.threshold);
                metrics.append(String.format(Locale.ROOT,"%s,%.8f,%.8f,%.8f,%.8f%n",id,base[0],
                        Math.hypot((r.target.x-x)*SX,(r.target.y-y)*SY),
                        Math.abs(PickVision.axis(base[1]-angle)),Math.abs(PickVision.axis(r.target.angle-angle))));
                detected++;
            }
            catch (IllegalArgumentException rejected) {
                System.out.println(id+" "+rejected.getMessage());
            }
        }
        Files.writeString(dir.resolve("labels.csv"),labels);
        Files.writeString(dir.resolve("error.csv"),metrics);
        String report=PickBench.score(dir,p);
        Files.writeString(dir.resolve("result.txt"),report);
        System.out.println(report.substring(0,report.indexOf("\n\n")));
        if (detected!=100 || !report.contains("正常命中 100/100") || !report.contains("错误检出 0/40")) {
            throw new AssertionError("Review the rejected or out-of-tolerance targets.");
        }
    }
}
