// SPDX-License-Identifier: GPL-3.0-or-later
package org.openpnp.studio.pick;

import java.awt.image.BufferedImage;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Single next-frame request. Never starts a camera or reuses a cached frame. */
public final class PassiveFrames {
    private final AtomicReference<CompletableFuture<BufferedImage>> pending=new AtomicReference<>();

    public CompletableFuture<BufferedImage> next() {
        var future=new CompletableFuture<BufferedImage>();
        if (!pending.compareAndSet(null,future)) {
            throw new IllegalStateException("已有采图请求，请稍后重试。");
        }
        future.whenComplete((image,error) -> pending.compareAndSet(future,null));
        return future.orTimeout(2,TimeUnit.SECONDS);
    }

    public boolean requested() {
        return pending.get()!=null;
    }

    public void accept(BufferedImage image) {
        var future=pending.getAndSet(null);
        if (future==null || future.isDone()) {
            return;
        }
        try {
            if (image==null) {
                throw new IllegalArgumentException("相机已切换、画面被过滤或采图失败。");
            }
            int w=image.getWidth(), h=image.getHeight();
            PickVision.checkSize(w,h);
            var copy=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            var g=copy.createGraphics();
            try {
                g.drawImage(image,0,0,null);
            }
            finally {
                g.dispose();
            }
            future.complete(copy);
        }
        catch (RuntimeException failure) {
            future.completeExceptionally(failure);
        }
    }
}
