// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import static org.junit.jupiter.api.Assertions.*;
import static org.openpnp.studio.pick.PickPractice.Case.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutionException;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PickAssistTest {
    @TempDir Path temp;

    private PickSession good() {
        return PickPractice.sample(COMPLETE);
    }

    @Test void replayScenariosAreMeasuredNotPreapproved() {
        String[] titles={"记录满足试点条件","测高检查未通过","识别检查未通过","试吸检查未通过","偏差不稳定，停止学习","试放超限，请停止",
                "0402 首次合格 100/100","0402 首次合格 99/100"};
        for (var c : PickPractice.Case.values()) {
            var r=PickPractice.sample(c).evaluate();
            assertEquals(titles[c.ordinal()],r.title);
            assertFalse(r.criteriaMet);
        }
    }

    @Test void rotationTranslationScaleAndSprocketAreIndependent() {
        var p=new PickProfile(good().profile);
        for (double angle : new double[]{-8,0,6,9}) {
            var r=PickVision.locate(PickPractice.image(0,false,angle,1.6,.8),p);
            assertEquals(.1584,r.dx,.0132);
            assertEquals(-.0924,r.dy,.0132);
            assertEquals(angle,r.target.angle,.35);
            assertEquals(2,r.holes.size());
            assertEquals(4,r.pitch,.05);
        }
        assertEquals(-89,PickVision.axis(91));
    }

    @Test void supports0805AndLightTray() {
        var img=PickPractice.image(0,false,5,2,1.25);
        var p=new PickProfile(good().profile.replace("0603","0805"));
        assertEquals(2,PickVision.locate(img,p).target.length,.04);
        for (int y=0; y<img.getHeight(); y++) {
            for (int x=0; x<img.getWidth(); x++) {
                img.setRGB(x,y,img.getRGB(x,y)^0xffffff);
            }
        }
        for (String mode : List.of("TRAY","LOOSE")) {
            var light=new PickProfile(good().profile.replace("0603","0805").replace("DARK","LIGHT").replace("TAPE8",mode));
            assertEquals(1.25,PickVision.locate(img,light).target.width,.04);
        }
    }

    @Test void emptyPocketNeverChoosesNeighbour() {
        var p=new PickProfile(good().profile);
        for (BufferedImage image : List.of(PickPractice.image(0,true,0,1.6,.8),
                PickPractice.image(0,false,0,2.8,1.4),new BufferedImage(300,300,BufferedImage.TYPE_INT_RGB))) {
            assertThrows(IllegalArgumentException.class,() -> PickVision.locate(image,p));
        }
        assertThrows(IllegalArgumentException.class,() -> PickVision.checkSize(5000,4000));
    }

    @Test void noHolesNoTapeAndNoStaleFrames() {
        var s=good();
        var image=PickPractice.image(0,false,0,1.6,.8);
        var cropped=image.getSubimage(0,200,960,360);
        assertThrows(IllegalArgumentException.class,() -> PickVision.locate(cropped,new PickProfile(s.profile)));
        var unstable=new PickSession(s.profile,s.height,s.trials,"test",
                List.of(image,image,PickPractice.image(8,false,0,1.6,.8)),true).evaluate();
        assertNull(unstable.reading);
        assertTrue(unstable.report.contains("漂移"));
        assertFalse(unstable.report.contains("顶面 Z"));
        var one=new PickSession(s.profile,s.height,s.trials,"test",List.of(image),true).evaluate();
        assertNotNull(one.reading);
        assertFalse(one.report.contains("顶面 Z"));
    }

    @Test void heightUsesIndependentCheckAndNoExtrapolation() {
        var s=good();
        var p=new PickProfile(s.profile);
        var z=HeightFit.evaluate(p,s.height);
        assertEquals(10.8,z.z,.001);
        assertEquals(.085,z.error,.001);
        for (String bad : List.of(s.height.replace(",CHECK,11,",",CHECK,11.6,"),
                s.height.replace(",3.9,",",-3.9,"),s.height.replace(",A,10,",",A,12,"),
                s.height.replace("TARGET,","BAD,"),s.height.replace("DEMO-01","wrong"),
                s.height.replaceAll("TARGET,,3.9,650,[0-9.]+","TARGET,,3.9,650,380"),
                s.height.replaceAll("(?m)^.*TARGET2.*$","").strip())) {
            assertThrows(IllegalArgumentException.class,() -> HeightFit.evaluate(p,bad));
        }
    }

    @Test void rejectMissingBudgetAndBadParameterFormat() {
        var s=good();
        for (String bad : List.of(s.profile.replace("0.0132","NaN"),s.profile+"slot=S04",
                s.profile.replace("N1-A","UNSET"),s.profile.replace("TAPE8","AUTO"))) {
            assertThrows(IllegalArgumentException.class,() -> new PickProfile(bad));
        }
        var t=s.profile.replace("PARALLAX","10.8");
        assertEquals(10.8,HeightFit.evaluate(new PickProfile(t),HeightFit.HEADER).z);
        for (String bad : List.of(t.replace("0.15","0.08"),t.replace("YES","NO"),t.replace("0.02","0"))) {
            assertThrows(IllegalArgumentException.class,() -> HeightFit.evaluate(new PickProfile(bad),HeightFit.HEADER));
        }
        assertThrows(IllegalArgumentException.class,() -> HeightFit.evaluate(new PickProfile(t),s.height));
    }

    @Test void independentTrialGroupsAndAxisRotation() {
        var s=good();
        var p=new PickProfile(s.profile);
        var r=TrialReview.analyze(p,s.trials.replace("0.1050,0.01,0.4,0","-0.01,0.1050,0.4,90"));
        assertTrue(r.qualified);
        assertTrue(r.report.contains("ΔX 0.1100"));
        assertTrue(r.report.contains("30 颗"));
        String shortSet=s.trials.substring(0,s.trials.lastIndexOf(p.key));
        assertFalse(TrialReview.analyze(p,shortSet).qualified);
        assertFalse(TrialReview.analyze(p,s.trials.replace("VERIFY,75,OK,0.0150","VERIFY,75,OK,0.1000")).qualified);
        for (String wrong : List.of(s.trials.replace(",T02,",",T01,"),s.trials.replace(",OK,",",FAIL,"),
                s.trials.replace(",PICK,",",PLACE,"),s.trials.replace(",75,",",Infinity,"),
                s.trials.replace(",75,",",44,"),s.trials.replace("R0603","R0805"))) {
            assertThrows(IllegalArgumentException.class,() -> TrialReview.analyze(p,wrong));
        }
    }

    @Test void recordsRoundTripWithoutOverwriting() throws Exception {
        var s=good();
        Path dir=PickFiles.save(temp,s);
        Path another=PickFiles.save(temp,s);
        assertNotEquals(dir,another);
        var result=PickFiles.load(dir).evaluate();
        assertTrue(result.report.contains("10.8000 mm"));
        assertTrue(result.report.contains("练习数据"));
        assertFalse(result.criteriaMet);
        Files.delete(dir.resolve("top-2.png"));
        assertThrows(IOException.class,() -> PickFiles.load(dir));
        assertThrows(IOException.class,() -> PickFiles.readImage(dir.resolve("trials.csv")));
    }

    @Test void callbacksAreNewAndIndependent() throws Exception {
        var buffer=new PassiveFrames();
        var image=PickPractice.image(0,false,0,1.6,.8);
        buffer.accept(image);
        var next=buffer.next();
        assertFalse(next.isDone());
        assertThrows(IllegalStateException.class,buffer::next);
        buffer.accept(image);
        int color=image.getRGB(10,10);
        image.setRGB(10,10,0);
        assertEquals(color,next.get().getRGB(10,10));
        assertFalse(buffer.requested());
        var filtered=buffer.next();
        buffer.accept(null);
        assertThrows(ExecutionException.class,filtered::get);
        assertThrows(ExecutionException.class,buffer.next()::get);
        assertFalse(buffer.requested());
    }

    private BufferedImage texture(int at) {
        var img=new BufferedImage(640,100,BufferedImage.TYPE_INT_RGB);
        var random=new Random(689);
        for (int y=24; y<=76; y++) {
            for (int x=at-26; x<=at+26; x++) {
                img.setRGB(x,y,random.nextInt(256)*0x10101);
            }
        }
        return img;
    }

    @Test void matchImagePairsAndRejectAmbiguity() throws Exception {
        var before=texture(500);
        var after=texture(200);
        var p=new PickProfile(good().profile);
        Files.writeString(temp.resolve("pairs.csv"),PairTracker.HEADER+"\n"+p.key+",P01,A,10,3.9,500,50\n");
        ImageIO.write(before,"png",temp.resolve("P01-a.png").toFile());
        ImageIO.write(after,"png",temp.resolve("P01-b.png").toFile());
        assertTrue(PairTracker.extract(temp,p).contains("500,200."));
        assertEquals(200,PairTracker.match(before,after,500,50,300),.02);
        assertThrows(IllegalArgumentException.class,() -> PairTracker.match(before,after,120,50,80));
        assertThrows(IllegalArgumentException.class,() -> PairTracker.match(before,after,500,50,-300));
        for (int x=185; x<=215; x++) {
            for (int y=34; y<=66; y++) {
                after.setRGB(x+40,y,after.getRGB(x,y));
            }
        }
        assertThrows(IllegalArgumentException.class,() -> PairTracker.match(before,after,500,50,300));
    }

    @Test void groundTruthCannotSilentlyDropBadScenes() throws Exception {
        var p=new PickProfile(good().profile);
        Path labels=temp.resolve("labels.csv");
        Files.writeString(labels,PickBench.LABELS+"\n"+p.key+",N01,OK,492,387,6\n"+p.key+",B01,BLOCK,,,\n");
        var img=PickPractice.image(0,false,6,1.6,.8);
        ImageIO.write(img,"png",temp.resolve("N01.png").toFile());
        assertThrows(IOException.class,() -> PickBench.score(temp,p));
        ImageIO.write(img,"png",temp.resolve("B01.png").toFile());
        String result=PickBench.score(temp,p);
        assertTrue(result.contains("正常命中 1/1"));
        assertTrue(result.contains("错误检出 1/1"));
        assertTrue(result.contains("未达到"));
    }

    @Test void microOpticalAxesAndTwoMillimetrePitch() {
        var data=PickPractice.sample(MICRO);
        var p=new PickProfile(data.profile);
        assertEquals(1,p.length);
        assertEquals(.5,p.width);
        assertTrue(data.evaluate().report.contains("三帧中位"));
        for (double angle : new double[]{-9.5,-2.25,0,3.75,9}) {
            var r=PickVision.locate(PickPractice.image(-5,false,angle,1,.5),p);
            assertEquals(.0924,r.dx,.004);
            assertEquals(-.0924,r.dy,.004);
            assertEquals(angle,r.target.angle,.3);
            assertEquals(1,r.target.length,.025);
            assertEquals(.5,r.target.width,.025);
            assertEquals(2,r.pitch,.025);
            assertEquals(2,r.holes.size());
        }
    }

    @Test void microRejectsEmptyWrongScaleAndBlurredEvidence() {
        var s=PickPractice.sample(MICRO);
        var p=new PickProfile(s.profile);
        assertThrows(IllegalArgumentException.class,() -> PickVision.locate(PickPractice.image(0,true,0,1,.5),p));
        assertThrows(IllegalArgumentException.class,() -> PickVision.locate(PickPractice.image(0,false,0,1.6,.8),p));
        assertThrows(IllegalArgumentException.class,() -> PickVision.locate(s.frames.get(0),
                new PickProfile(s.profile.replace("0.0132","0.037"))));
        var faint=PickPractice.image(0,false,0,1,.5);
        for (int y=360;y<414;y++) {
            for (int x=433;x<457;x++) {
                faint.setRGB(x,y,0x788080);
            }
        }
        assertThrows(IllegalArgumentException.class,() -> PickVision.locate(faint,p));
        assertThrows(IllegalArgumentException.class,() -> new PickProfile(s.profile.replace("maxXY=0.05","maxXY=0.10")));
        assertThrows(IllegalArgumentException.class,() -> new PickProfile(s.profile.replace("maxAngle=2","maxAngle=3")));
    }

    @Test void microChecksAllThreePairsForDrift() {
        var s=PickPractice.sample(MICRO);
        var frames=List.of(s.frames.get(0),s.frames.get(1),PickPractice.image(-1,false,6,1,.5));
        var r=new PickSession(s.profile,s.height,s.trials,"test",frames,true).evaluate();
        assertNull(r.reading);
        assertTrue(r.report.contains("漂移"));
        assertFalse(r.report.contains("顶面 Z"));
    }

    @Test void microInsistsOnOneHundredConsecutiveFirstPasses() {
        var s=PickPractice.sample(MICRO);
        var p=new PickProfile(s.profile);
        var r=TrialReview.analyze(p,s.trials);
        assertTrue(r.qualified);
        assertTrue(r.title.contains("100/100"));
        assertFalse(s.evaluate().criteriaMet);
        var fewer=TrialReview.analyze(p,s.trials.substring(0,s.trials.lastIndexOf(p.key)));
        assertFalse(fewer.qualified);
        assertTrue(fewer.report.contains("还缺 1 颗"));
        assertThrows(IllegalArgumentException.class,() -> TrialReview.analyze(p,s.trials.replace("P041","P101")));
        assertThrows(IllegalArgumentException.class,() -> TrialReview.analyze(p,s.trials.replace("FIRST","OK")));
        assertThrows(IllegalArgumentException.class,() -> TrialReview.analyze(p,s.trials.replace("FIRST,0.0118","FIRST,NaN")));
        String row=s.trials.lines().filter(v -> v.contains("P001")).findFirst().orElseThrow();
        for (String bad : List.of("75,FIRST,0.04,0.04,0,0","75,FIRST,0,0,-2.01,0","12,FIRST,0,0,0,0",
                ",DROP,,,,",",MISS,,,,",",FAIL,,,,","75,RETRY,0,0,0,0")) {
            r=TrialReview.analyze(p,s.trials.replace(row,p.key+",P001,PLACE,"+bad));
            assertFalse(r.qualified);
            assertTrue(r.title.contains("99/100"));
            assertTrue(r.report.contains("P001"));
        }
        r=TrialReview.analyze(p,s.trials+p.key+",P101,PLACE,,MISS,,,,\n");
        assertFalse(r.qualified);
        assertTrue(r.title.contains("100/101"));
    }

    @Test void reflective0402RequiresBothEndsAndAnOuterBoundary() {
        var p=new PickProfile(PickPractice.sample(MICRO).profile.replace("TAPE8","TRAY")
                .replace("0.0132","0.0125"));
        for (int ends=0;ends<=4;ends++) {
            var im=new BufferedImage(200,200,BufferedImage.TYPE_INT_RGB);
            var g=im.createGraphics();
            g.setColor(new java.awt.Color(224,224,224));
            g.fillRect(0,0,200,200);
            g.setColor(java.awt.Color.DARK_GRAY);
            g.fillRect(70,80,60,40);
            g.setColor(ends==4 ? new java.awt.Color(218,218,218) : new java.awt.Color(180,180,180));
            if (ends==1 || ends>=3) {
                g.fillRect(60,80,10,40);
            }
            if (ends>=2) {
                g.fillRect(130,80,10,40);
            }
            g.dispose();
            if (ends==3) {
                var target=PickVision.locate(im,p).target;
                assertEquals(100,target.x,.1);
                assertEquals(100,target.y,.1);
                assertEquals(1,target.length,.01);
            }
            else {
                assertThrows(IllegalArgumentException.class,() -> PickVision.locate(im,p));
            }
        }
    }
}
