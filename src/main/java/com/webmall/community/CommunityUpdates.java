package com.webmall.community;

import com.webmall.identity.service.RecoveryMail;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

@Service
public class CommunityUpdates {
    record Change(String target, boolean alert) {}
    private final Map<String,List<SseEmitter>> listeners=new ConcurrentHashMap<>();
    private final RecoveryMail mail;
    private final JdbcClient db;
    private final ExecutorService worker=new ThreadPoolExecutor(1,2,30,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(250),new ThreadPoolExecutor.DiscardPolicy());

    CommunityUpdates(RecoveryMail mail,JdbcClient db) {
        this.mail=mail;
        this.db=db;
    }

    @jakarta.annotation.PreDestroy
    void close() { worker.shutdownNow(); }

    // No content or identifiers in the stream. Every reload uses normal session and audience checks.
    SseEmitter subscribe(String actor) throws IOException {
        var emitter=new SseEmitter(45000L);
        emitter.onCompletion(()->listeners.computeIfPresent(actor,(key,values)->{
            values.remove(emitter);
            return values.isEmpty()?null:values;
        }));
        listeners.compute(actor,(key,values)->{
            if(values==null) values=new CopyOnWriteArrayList<>();
            if(values.size()>=5) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
            values.add(emitter);
            return values;
        });
        emitter.send(SseEmitter.event().comment("connected").reconnectTime(3000));
        return emitter;
    }

    @TransactionalEventListener
    public void committed(Change change) {
        worker.execute(()->{
            String target=change.target();
            for(var channel:listeners.getOrDefault(target,List.of())) {
                try { channel.send(SseEmitter.event().data("refresh")); }
                catch(IOException|IllegalStateException ignored) { channel.complete(); }
            }
            if (!change.alert() || !mail.customerEnabled()) return;
            // One generic, opt-in alert per hour, never send private text or a sender identifier.
            var now=java.time.Instant.now();
            if(db.sql("update social_profile set last_alert=? where handle=? and email_alerts and (last_alert is null or last_alert<?)")
                    .params(java.sql.Timestamp.from(now),target,java.sql.Timestamp.from(now.minusSeconds(3600))).update()==0) return;
            db.sql("select u.email from app_user u join social_profile a on a.user_id=u.id where a.handle=? and u.status='ACTIVE' and a.email_alerts")
                    .param(target).query(String.class).optional().ifPresent(email->{
                        try { mail.communityNotice(email); }
                        catch(RuntimeException e) { org.slf4j.LoggerFactory.getLogger(CommunityUpdates.class).warn("Community email delivery failed"); }
                    });
        });
    }
}
