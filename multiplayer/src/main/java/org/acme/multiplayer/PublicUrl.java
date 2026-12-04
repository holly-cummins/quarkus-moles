package org.acme.multiplayer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import jakarta.enterprise.context.ApplicationScoped;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * The address the game is reachable on from outside. The ngrok extension starts the tunnel when the controller runs in
 * dev mode, a moment after start-up, but doesn't hand over its address, so ask the ngrok agent's local API for it.
 */
@ApplicationScoped
public class PublicUrl {

    /** Use this address instead of asking ngrok, such as one the tunnel has been given some other way. */
    @ConfigProperty(name = "multiplayer.public-url")
    Optional<String> configured;

    /** The domain given to the ngrok extension, if any, which is then the tunnel's address. */
    @ConfigProperty(name = "quarkus.ngrok.domain")
    Optional<String> domain;

    @ConfigProperty(name = "multiplayer.ngrok-api", defaultValue = "http://127.0.0.1:4040/api/tunnels")
    String api;

    @ConfigProperty(name = "multiplayer.wait", defaultValue = "60s")
    Duration wait;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private volatile String found;

    /** Waits for the tunnel to come up, and returns its address with no trailing slash, or empty if it never does. */
    public Optional<String> get() throws InterruptedException {
        if (found != null) {
            return Optional.of(found);
        }
        if (configured.isPresent()) {
            return Optional.of(found = strip(configured.get()));
        }
        if (domain.isPresent()) {
            return Optional.of(found = "https://" + domain.get());
        }
        long deadline = System.nanoTime() + wait.toNanos();
        do {
            Optional<String> url = ask();
            if (url.isPresent()) {
                found = url.get();
                return url;
            }
            Thread.sleep(500);
        } while (System.nanoTime() < deadline);
        return Optional.empty();
    }

    private Optional<String> ask() throws InterruptedException {
        try {
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(api)).timeout(Duration.ofSeconds(2))
                    .build(), HttpResponse.BodyHandlers.ofString());
            return response.statusCode() == 200 ? choose(response.body()) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** The https address of the first tunnel in ngrok's answer. */
    static Optional<String> choose(String json) {
        JsonArray tunnels = new JsonObject(json).getJsonArray("tunnels");
        if (tunnels == null) {
            return Optional.empty();
        }
        return tunnels.stream().map(t -> ((JsonObject) t).getString("public_url"))
                .filter(url -> url != null && url.startsWith("https://")).findFirst().map(PublicUrl::strip);
    }

    private static String strip(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
