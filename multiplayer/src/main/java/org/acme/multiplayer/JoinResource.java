package org.acme.multiplayer;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

import io.smallrye.common.annotation.Blocking;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Response;

/**
 * What the players reach through the tunnel, and what the moles ask for on this machine:
 * <ul>
 * <li>{@code /qr/N}: mole N's QR code, which points at {@code /mole/N} on the public address. Only the moles use it.
 * <li>{@code /mole/N}: what a player gets from scanning it: hello from Quarkus, and then mole N closes.
 * </ul>
 */
@Path("/")
public class JoinResource {

    private static final String HELLO = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Hello from Quarkus</title>
            <style>
            body { font-family: sans-serif; text-align: center; margin: 3rem 1rem; }
            img { max-width: 60vw; max-height: 40vh; }
            </style>
            </head>
            <body>
            <img src="/logo.png" alt="Quarkus">
            <h1>Hello from Quarkus!</h1>
            <p>You found a mole, and it's shutting down now.</p>
            </body>
            </html>
            """;

    @Inject
    PublicUrl publicUrl;

    @GET
    @Path("qr/{id}")
    @Produces("image/png")
    @Blocking
    public Response qr(@PathParam("id") int id) throws InterruptedException {
        Optional<String> base = publicUrl.get();
        if (base.isEmpty()) {
            return Response.status(Response.Status.SERVICE_UNAVAILABLE).entity("No ngrok tunnel yet").build();
        }
        return Response.ok(Qr.png(base.get() + "/mole/" + id)).build();
    }

    @GET
    @Path("mole/{id}")
    @Produces("text/html")
    public String hello(@PathParam("id") int id) {
        Moles.close(id);
        return HELLO;
    }

    @GET
    @Path("logo.png")
    @Produces("image/png")
    public byte[] logo() throws IOException {
        try (InputStream in = JoinResource.class.getResourceAsStream("/quarkus-hand-drawn.png")) {
            return in.readAllBytes();
        }
    }
}
