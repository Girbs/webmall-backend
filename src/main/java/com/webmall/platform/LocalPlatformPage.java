package com.webmall.platform;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Serve the React entry point when the local backend also hosts the portal build. */
@Controller
@Profile("local-platform")
class LocalPlatformPage {
    @GetMapping({"/platform", "/platform/"})
    String platform() {
        return "forward:/index.html";
    }
}
