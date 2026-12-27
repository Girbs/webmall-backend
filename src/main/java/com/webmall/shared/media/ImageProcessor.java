package com.webmall.shared.media;

import com.webmall.shared.exception.BusinessRuleException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Map;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Component;

@Component
public class ImageProcessor {
    private static final int LIMIT = 5 * 1024 * 1024;
    private static final Map<String,String> TYPES = Map.of("image/jpeg","JPEG","image/png","PNG","image/webp","WebP");
    private final Semaphore slots = new Semaphore(2);

    public record Image(byte[] bytes, int width, int height) {}

    public void validate(String type, long size) {
        if (type == null || !TYPES.containsKey(type) || size < 1 || size > LIMIT)
            throw new BusinessRuleException("Choose a JPEG, PNG or WebP file up to 5 MB.");
    }

    // Publish only decoded pixels, never the supplied file, metadata or appended bytes.
    public Image process(InputStream stream, String type, int size) {
        validate(type, size);
        if (!slots.tryAcquire()) throw new BusinessRuleException("Image processing is busy. Please retry.");
        try {
            byte[] input = stream.readNBytes(size + 1);
            if (input.length != size) throw new IOException();
            try (var source = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
                var reader = ImageIO.getImageReaders(source).next();
                try {
                    if (!reader.getFormatName().equalsIgnoreCase(TYPES.get(type))) throw new IOException();
                    reader.setInput(source, true, true);
                    int w = reader.getWidth(0), h = reader.getHeight(0);
                    if (w > 8192 || h > 8192 || (long) w*h > 16000000)
                        throw new BusinessRuleException("Use an image up to 16 megapixels and 8192 pixels per side.");
                    var pixels = reader.read(0);
                    double scale = Math.min(1, 1600.0 / Math.max(w,h));
                    int width = Math.max(1,(int)Math.round(w*scale)), height = Math.max(1,(int)Math.round(h*scale));
                    var result = new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
                    var g = result.createGraphics();
                    try {
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                        g.drawImage(pixels,0,0,width,height,Color.WHITE,null);
                    } finally { g.dispose(); }
                    var out = new ByteArrayOutputStream();
                    try (var target = new MemoryCacheImageOutputStream(out)) {
                        if (!ImageIO.write(result,"jpeg",target)) throw new IOException();
                    }
                    return new Image(out.toByteArray(),width,height);
                } finally { reader.dispose(); }
            }
        } catch (BusinessRuleException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BusinessRuleException("Check that this image is complete and matches its file type and size.");
        } finally { slots.release(); }
    }
}
