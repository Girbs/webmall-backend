package com.webmall.community;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

@Service
public class CommunityPhotos {
    private final Path directory;
    private final JdbcClient db;

    CommunityPhotos(JdbcClient db,@Value("${WEBMALL_COMMUNITY_MEDIA:}") String root) {
        this.db=db;
        directory=root.isBlank()?null:Path.of(root).toAbsolutePath();
    }

    boolean enabled() { return directory!=null; }

    private Path file(String key,boolean thumb) {
        if (!enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        return directory.resolve(UUID.fromString(key)+(thumb?"-small":"")+".jpg");
    }

    byte[] get(String key,boolean thumb) {
        try {
            return Files.readAllBytes(file(key,thumb));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private void cleanup(String key,int outcome) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                if (status!=outcome || !enabled()) return;
                try {
                    Files.deleteIfExists(file(key,false));
                    Files.deleteIfExists(file(key,true));
                } catch (IOException e) {
                    org.slf4j.LoggerFactory.getLogger(CommunityPhotos.class).warn("Community media cleanup failed");
                }
            }
        });
    }

    void remove(String key) {
        db.sql("delete from social_photo where storage_key=?").param(key).update();
        cleanup(key,TransactionSynchronization.STATUS_COMMITTED);
    }

    void save(Long post,String profile,int slot,String data) {
        if (!enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        String key=UUID.randomUUID().toString();
        BufferedImage source=decode(data);
        cleanup(key,TransactionSynchronization.STATUS_ROLLED_BACK);
        try {
            Files.createDirectories(directory);
            render(source,1600,file(key,false));
            render(source,profile==null?720:240,file(key,true));
        } catch(IOException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
        db.sql("insert into social_photo(storage_key,post,profile,slot) values(?,?,?,?)").params(key,post,profile,slot).update();
    }

    private BufferedImage decode(String data) {
        try(var input=new MemoryCacheImageInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(data)))) {
            var readers=ImageIO.getImageReaders(input);
            CommunityApi.check(readers.hasNext());
            var reader=readers.next();
            try {
                CommunityApi.check(Set.of("JPEG","PNG").contains(reader.getFormatName().toUpperCase(java.util.Locale.ROOT)));
                reader.setInput(input,true,true);
                CommunityApi.check((long)reader.getWidth(0)*reader.getHeight(0)<=8000000);
                return reader.read(0);
            } finally { reader.dispose(); }
        } catch(IOException|IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private void render(BufferedImage source,int bound,Path path) throws IOException {
        double scale=Math.min(1d,(double)bound/Math.max(source.getWidth(),source.getHeight()));
        var image=new BufferedImage(Math.max(1,(int)(source.getWidth()*scale)),Math.max(1,(int)(source.getHeight()*scale)),BufferedImage.TYPE_INT_RGB);
        Graphics2D g=image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(source,0,0,image.getWidth(),image.getHeight(),Color.WHITE,null);
        } finally { g.dispose(); }
        try(var out=Files.newOutputStream(path,StandardOpenOption.CREATE_NEW)) {
            ImageIO.write(image,"jpg",out);
        }
    }
}
