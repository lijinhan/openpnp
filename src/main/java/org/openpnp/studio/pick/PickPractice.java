// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Locale;

/** Synthetic inputs pass through exactly the same measurements as an imported recording. */
public final class PickPractice {
    private PickPractice() {
    }

    public enum Case {
        COMPLETE, NO_HEIGHT, EMPTY, VACUUM, DRIFT, MISPLACED, MICRO, RETRY
    }

    public static PickSession sample(Case scenario) {
        boolean micro=scenario==Case.MICRO || scenario==Case.RETRY;
        String setup=PickProfile.TEMPLATE.replace("session=UNSET","session=DEMO-01")
                .replace("part=UNSET","part=R0603").replace("slot=UNSET","slot=S03")
                .replace("tip=UNSET","tip=N1-A").replace("revision=UNSET","revision=R1")
                .replace("0.01302","0.0132").replace("0.01309","0.0132").replace("verified=NO","verified=YES")
                .replace("zUncertainty=0","zUncertainty=0.02").replace("zMargin=0","zMargin=0.15")
                .replace("mechanical=0","mechanical=0.03").replace("material=0","material=0.03")
                .replace("vacLow=0","vacLow=60").replace("vacHigh=0","vacHigh=90");
        if (scenario!=Case.NO_HEIGHT) {
            setup=setup.replace("UNKNOWN","PARALLAX");
        }
        if (micro) {
            setup=setup.replace("0603","0402").replace("DEMO-01","DEMO-0402");
        }
        String key=new PickProfile(setup).key;
        StringBuilder heights=new StringBuilder(HeightFit.HEADER+"\n");
        StringBuilder trials=new StringBuilder(TrialReview.HEADER+"\n");
        var frames=new ArrayList<BufferedImage>();
        for (int i=-1; i<=1; i++) {
            frames.add(micro ? image(i==0 ? 1 : 0,false,6,1,.5) : image(i,scenario==Case.EMPTY,6,1.6,.8));
        }
        if (scenario!=Case.NO_HEIGHT) {
            String[] names={"A","B","CHECK","TARGET"}, z={"10","12","11",""};
            double[] scales={.014,.012,.013,.0132};
            for (int i=0; i<names.length; i++) {
                for (int n=0; n<3; n++) {
                    heights.append(String.format(Locale.ROOT,"%s,%s%d,%s,%s,3.9,650,%.5f%n",
                            key,names[i],n,names[i],z[i],650-3.9/scales[i]+(n-1)*.1));
                }
            }
            for (int i=1; i<=(micro ? 106 : 36); i++) {
                String phase=i<=3 ? "PICK" : i<=6 ? "VERIFY" : "PLACE";
                int pressure=scenario==Case.VACUUM && i==2 ? 20 : 75;
                double x=i<=3 ? .10+.005*i : .01+i%3*.005;
                if (scenario==Case.DRIFT && i==3) {
                    x=-.12;
                }
                if (scenario==Case.MISPLACED && i==30) {
                    x=.09;
                }
                if (micro && i>6) {
                    String outcome=scenario==Case.RETRY && i==47 ? "RETRY" : "FIRST";
                    trials.append(String.format(Locale.ROOT,"%s,P%03d,PLACE,75,%s,%.4f,%.4f,%.2f,0%n",
                            key,i-6,outcome,.018*Math.sin(i),.013*Math.cos(2*i),.65*Math.sin(3*i)));
                }
                else {
                    trials.append(String.format(Locale.ROOT,"%s,T%02d,%s,%d,OK,%.4f,0.01,0.4,0%n",key,i,phase,pressure,x));
                }
                if (pressure==20 || scenario==Case.DRIFT && i==3 || x==.09) {
                    break;
                }
            }
        }
        if (scenario==Case.EMPTY) {
            trials=new StringBuilder(TrialReview.HEADER+"\n");
        }
        return new PickSession(setup,heights.toString(),trials.toString(),"合成料带",frames,true);
    }

    static BufferedImage image(int shift,boolean empty,double degrees,double length,double width) {
        var image=new BufferedImage(960,760,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0xC4CECA));
        g.fillRect(0,0,960,760);
        g.translate(492+shift,387);
        g.rotate(-Math.toRadians(degrees));
        g.scale(1/.0132,1/.0132);
        g.setColor(new Color(0xEBE7D6));
        g.fill(new java.awt.geom.Rectangle2D.Double(-10,-5.25,20,8));
        for (int i=-2; i<=2; i++) {
            g.setColor(new Color(0x303943));
            g.fill(new java.awt.geom.Ellipse2D.Double(i*4+1.25,-4.25,1.5,1.5));
        }
        double pitch=length==1 ? 2 : 4;
        for (int i=-3; i<=3; i++) {
            double x=i*pitch-length/2;
            g.setColor(new Color(0xA9AFAE));
            g.fill(new java.awt.geom.RoundRectangle2D.Double(x-.16,-width/2-.15,length+.32,width+.30,.25,.25));
            if (!empty || i!=0) {
                g.setColor(new Color(0x252D37));
                g.fill(new java.awt.geom.RoundRectangle2D.Double(x,-width/2,length,width,.09,.09));
                g.setColor(new Color(0x647475));
                double end=length==1 ? .13 : .18;
                for (double t : new double[]{x,x+length-end}) {
                    g.fill(new java.awt.geom.Rectangle2D.Double(t,-width/2,end,width));
                }
            }
        }
        g.dispose();
        return image;
    }
}
