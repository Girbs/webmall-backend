package com.webmall.company.service;

import com.webmall.shared.exception.BusinessRuleException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;

public final class StorefrontBanner {
    static String key(long company, boolean logo, java.util.UUID id) {
        return "merchants/" + company + "/branding/" + (logo ? "logo/" + id + ".png" : "banner/" + id + ".jpg");
    }

    public static String identifier(String key) {
        return key == null ? null : key.substring(key.lastIndexOf('/') + 1, key.lastIndexOf('.'));
    }

    private StorefrontBanner() {}

    // Bound dimensions before decoding and strip metadata by re-encoding the pixels.
    static byte[] decode(String data, boolean logo) {
        String format = logo ? "png" : "jpeg";
        var reader = ImageIO.getImageReadersByFormatName(format).next();
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(data)))) {
            reader.setInput(input);
            if (reader.getWidth(0) > (logo ? 512 : 1920) || reader.getHeight(0) > (logo ? 512 : 1080)) throw new IOException();
            var output = new ByteArrayOutputStream();
            if (!ImageIO.write(reader.read(0), format, output)) throw new IOException();
            return output.toByteArray();
        } catch (IOException | IllegalArgumentException e) {
            throw new BusinessRuleException(logo ? "Choose a valid logo up to 512 × 512 pixels." : "Choose a valid banner photo up to 1920 × 1080 pixels.");
        } finally {
            reader.dispose();
        }
    }
}
