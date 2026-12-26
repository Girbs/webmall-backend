package com.webmall.company.service;

import com.webmall.shared.exception.BusinessRuleException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

final class StorefrontBanner {
    private StorefrontBanner() {}

    // Bound dimensions before decoding and strip metadata by re-encoding the pixels.
    static byte[] decode(String data) {
        var reader = ImageIO.getImageReadersByFormatName("jpeg").next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(data)))) {
            reader.setInput(input);
            if (reader.getWidth(0) > 1920 || reader.getHeight(0) > 1080) throw new IOException();
            var output = new ByteArrayOutputStream();
            if (!ImageIO.write(reader.read(0), "jpeg", output)) throw new IOException();
            return output.toByteArray();
        } catch (IOException | IllegalArgumentException e) {
            throw new BusinessRuleException("Choose a valid banner photo up to 1920 × 1080 pixels.");
        } finally {
            reader.dispose();
        }
    }
}
