// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import static org.openpnp.studio.pick.PickProfile.bound;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Offline, horizontal two-view registration of a marked top-surface patch. */
public final class PairTracker {
    public static final String HEADER="key,id,plane,zMm,travelMm,xBeforePx,yBeforePx";
    private static final int R=10, N=(R*2+1)*(R*2+1);

    private PairTracker() {
    }

    private static double gray(BufferedImage image,int x,int y) {
        int rgb=image.getRGB(x,y);
        return ((rgb>>16&255)+2*(rgb>>8&255)+(rgb&255))*.25;
    }

    private static double score(double[] patch,double norm,BufferedImage image,int x,int y) {
        double sum=0, sum2=0, product=0;
        int n=0;
        for (int v=y-R; v<=y+R; v++) {
            for (int u=x-R; u<=x+R; u++) {
                double b=gray(image,u,v);
                sum+=b;
                sum2+=b*b;
                product+=patch[n++]*b;
            }
        }
        double variance=sum2-sum*sum/N;
        return variance<100*N ? -1 : product/Math.sqrt(norm*variance);
    }

    static double match(BufferedImage before,BufferedImage after,int x,int y,double pixelTravel) {
        int w=before.getWidth(), h=before.getHeight();
        if (w!=after.getWidth() || h!=after.getHeight() || x<R || x>=w-R || y<R+3 || y>=h-R-3) {
            throw new IllegalArgumentException("特征贴边或图像尺寸不一致。");
        }
        double[] patch=new double[N];
        double mean=0, norm=0;
        int n=0;
        for (int v=y-R; v<=y+R; v++) {
            for (int u=x-R; u<=x+R; u++) {
                patch[n]=gray(before,u,v);
                mean+=patch[n++];
            }
        }
        for (int i=0; i<N; i++) {
            patch[i]-=mean/N;
            norm+=patch[i]*patch[i];
        }
        if (norm<100*N) {
            throw new IllegalArgumentException("顶面特征缺乏纹理，无法可靠追踪。");
        }
        int expected=(int)Math.round(x-pixelTravel);
        int range=(int)Math.ceil(Math.abs(pixelTravel)*.20)+3;
        int start=Math.max(R,expected-range), end=Math.min(w-1-R,expected+range);
        if (end-start<8) {
            throw new IllegalArgumentException("特征预计移出视野。");
        }
        double[] scores=new double[end-start+1];
        double best=-2;
        int index=-1, dy=0;
        for (int i=0; i<scores.length; i++) {
            scores[i]=-1;
            for (int v=-3; v<=3; v++) {
                double s=score(patch,norm,after,start+i,y+v);
                scores[i]=Math.max(scores[i],s);
                if (s>best) {
                    best=s;
                    index=i;
                    dy=v;
                }
            }
        }
        if (best<.92 || Math.abs(dy)>2 || index<1 || index>=scores.length-1) {
            throw new IllegalArgumentException("两视点匹配不足或纵向漂移，请核对图像与基准。");
        }
        for (int i=0; i<scores.length; i++) {
            if (Math.abs(i-index)>3 && best-scores[i]<.08) {
                throw new IllegalArgumentException("存在多个相似的顶面特征，拒绝自动估高。");
            }
        }
        double left=score(patch,norm,after,start+index-1,y+dy);
        double right=score(patch,norm,after,start+index+1,y+dy);
        double curve=2*best-left-right;
        if (curve<.015) {
            throw new IllegalArgumentException("特征峰值过平，不能可靠定位。");
        }
        // An exact integer match must not be biased by asymmetric neighbouring scores.
        if (best>=1-1e-12) {
            return start+index;
        }
        return start+index+.5*(right-left)/curve;
    }

    public static String extract(Path dir,PickProfile p) throws IOException {
        var rows=HeightFit.rows(PickFiles.text(dir,"pairs.csv"),HEADER,p.key);
        if (rows.isEmpty() || rows.size()>60) {
            throw new IllegalArgumentException("每次请提供 1 至 60 对图像。");
        }
        StringBuilder out=new StringBuilder(HeightFit.HEADER+"\n");
        Set<String> ids=new HashSet<>();
        for (String[] row : rows) {
            String id=row[1];
            if (!ids.add(id.toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException("图像编号重复。");
            }
            double travel=bound(row[4],-50,50,"travelMm");
            int x=Integer.parseInt(row[5]), y=Integer.parseInt(row[6]);
            try {
                double found=match(PickFiles.readImage(dir.resolve(id+"-a.png")),
                        PickFiles.readImage(dir.resolve(id+"-b.png")),x,y,travel/p.sx);
                out.append(String.join(",",p.key,id,row[2],row[3],row[4],row[5],PickVision.format(found))).append('\n');
            }
            catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException(id+" · "+invalid.getMessage(),invalid);
            }
        }
        return out.toString();
    }
}
