package com.webmall.shared.media;

import com.webmall.shared.exception.BusinessRuleException;
import jakarta.annotation.PreDestroy;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.cloudfront.CloudFrontUtilities;
import software.amazon.awssdk.services.cloudfront.model.CannedSignerRequest;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.*;
import java.util.Base64;

@Service
public class MediaStorage {
    private final CloudFrontUtilities signer = CloudFrontUtilities.create();
    private String base, bucket, keyId;
    private PrivateKey privateKey;
    private S3Client s3;

    public MediaStorage(Environment env) {
        if (!env.getProperty("MEDIA_SIGNED_DELIVERY_ENABLED", Boolean.class, false)) return;
        if (env.getProperty("webmall.security.mock-auth.enabled", Boolean.class, false))
            throw new IllegalStateException("Media storage requires real merchant authentication.");
        try {
            base = env.getRequiredProperty("aws.s3.media-base-url").replaceAll("/+$", "");
            URI uri = URI.create(base);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo()!=null
                    || uri.getQuery()!=null || uri.getFragment()!=null || !uri.getPath().isEmpty())
                throw new IllegalArgumentException();
            bucket = env.getRequiredProperty("aws.s3.bucket");
            keyId = env.getRequiredProperty("MEDIA_CLOUDFRONT_KEY_ID");
            if (bucket.isBlank() || keyId.isBlank()) throw new IllegalArgumentException();
            String pem = env.getRequiredProperty("MEDIA_CLOUDFRONT_PRIVATE_KEY")
                    .replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","")
                    .replace("\\n","").replaceAll("\\s","");
            privateKey = KeyFactory.getInstance("RSA").generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
            s3 = S3Client.builder().httpClientBuilder(UrlConnectionHttpClient.builder())
                    .region(Region.of(env.getRequiredProperty("aws.s3.region")))
                    .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(20))
                            .apiCallAttemptTimeout(Duration.ofSeconds(9))).build();
        } catch (Exception ignored) {
            throw new IllegalStateException("Check S3 and CloudFront signing configuration.");
        }
    }

    public boolean enabled() { return s3 != null; }

    public String url(String key) {
        if (!enabled()) throw unavailable();
        return signer.getSignedUrlWithCannedPolicy(CannedSignerRequest.builder()
                .resourceUrl(base + "/" + key).keyPairId(keyId).privateKey(privateKey)
                .expirationDate(Instant.ofEpochSecond((Instant.now().getEpochSecond() / 300 + 3) * 300)).build()).url();
    }

    public void put(String key, byte[] data, String type) {
        try {
            String checksum = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(data));
            s3.putObject(b -> b.bucket(bucket).key(key).contentType(type).checksumSHA256(checksum)
                    .cacheControl("private, no-store"), RequestBody.fromBytes(data));
        } catch (Exception ignored) {
            throw unavailable();
        }
    }

    public void verify(String key, byte[] expected) {
        try {
            byte[] stored = s3.getObjectAsBytes(b -> b.bucket(bucket).key(key)).asByteArray();
            if (!java.util.Arrays.equals(stored, expected)) throw unavailable();
        } catch (RuntimeException failure) {
            throw unavailable();
        }
    }

    public void remove(String key) {
        try {
            s3.deleteObject(b -> b.bucket(bucket).key(key));
        } catch (RuntimeException ignored) {
            throw unavailable();
        }
    }

    private BusinessRuleException unavailable() {
        return new BusinessRuleException("Image storage is unavailable. Please try again later.");
    }

    @PreDestroy public void close() { if (enabled()) s3.close(); }
}
