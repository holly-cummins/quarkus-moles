package org.acme.multiplayer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

@QuarkusTest
class JoinResourceTest {

    private static HttpResponse<byte[]> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:8081" + path)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void aMoleHasAQrCode() throws Exception {
        HttpResponse<byte[]> response = get("/qr/3");
        assertEquals(200, response.statusCode());
        assertEquals("image/png", response.headers().firstValue("content-type").orElseThrow());
    }

    @Test
    void scanningSaysHelloWithTheLogo() throws Exception {
        HttpResponse<byte[]> page = get("/mole/3");
        assertEquals(200, page.statusCode());
        assertTrue(new String(page.body()).contains("Hello from Quarkus"));
        assertEquals(200, get("/logo.png").statusCode());
    }
}
