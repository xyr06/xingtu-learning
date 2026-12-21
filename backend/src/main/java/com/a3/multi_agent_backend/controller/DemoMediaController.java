package com.a3.multi_agent_backend.controller;

import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Set;

@RestController
@Profile("demo")
public class DemoMediaController {
    @GetMapping("/demo/media/{name}")
    public ResponseEntity<Resource> media(@PathVariable String name) {
        if (!Set.of("transport-demo.mp4","network-cover.svg").contains(name)) return ResponseEntity.notFound().build();
        var resource=new ClassPathResource("demo/"+name);
        if(!resource.exists()) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().header("Content-Type", name.endsWith(".mp4")?"video/mp4":"image/svg+xml").body(resource);
    }
}
