package com.lab.demo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.InetAddress;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
public class InfoController {

    // Vient d'un ConfigMap (configuration NON sensible)
    @Value("${app.message:message par defaut}")
    private String message;

    // Vient d'un Secret Kubernetes (donnée sensible) — jamais dans l'image !
    @Value("${app.api-key:}")
    private String apiKey;

    // Vient du Chart Helm (version déployée)
    @Value("${app.version:inconnue}")
    private String version;

    @GetMapping("/api/info")
    public Map<String, Object> info() throws Exception {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("message", message);
        r.put("version", version);
        r.put("nouveaute", "v1.1 - nouvelle fonctionnalite");
        r.put("pod", InetAddress.getLocalHost().getHostName()); // montre quel pod répond
        // On ne renvoie JAMAIS un secret en clair : on montre seulement s'il est chargé
        r.put("secretCharge", !apiKey.isBlank());
        r.put("secretApercu", apiKey.isBlank() ? "" : apiKey.substring(0, Math.min(3, apiKey.length())) + "***");
        return r;
    }
}
