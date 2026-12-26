package com.webmall.community;

import com.webmall.community.CommunityAccess.Viewer;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

abstract class CommunityApi {
    static final String ROOT = "/webmall/api/v1/community";
    @org.springframework.beans.factory.annotation.Autowired
    CommunityPhotos photos;
    final JdbcClient db;
    final CommunityAccess access;

    CommunityApi(JdbcClient db, CommunityAccess access) {
        this.db = db;
        this.access = access;
    }

    @ModelAttribute
    void identify(HttpServletRequest request, @RequestParam(defaultValue="false") boolean business,
                  jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control","private, no-store");
        Viewer viewer = access.resolve(request,business);
        if (!request.getMethod().equals("GET")) {
            if (viewer.user()==null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            String expected=request.getParameter("asProfile");
            if(expected!=null && !expected.equals(viewer.handle())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            limit(viewer.user());
        }
        request.setAttribute("viewer", viewer);
    }

    private static final Map<Long,Integer> attempts = new HashMap<>();
    private static long window;
    private static synchronized void limit(Long user) {
        long minute = Instant.now().getEpochSecond()/60;
        if (minute!=window) {
            window=minute;
            attempts.clear();
        }
        if (attempts.merge(user,1,Integer::sum)>45) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
    }

    static void check(boolean valid) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
}
