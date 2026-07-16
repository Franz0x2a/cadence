package com.cadence.api.web;

import java.io.IOException;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.InternalServerErrorException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/")
@Produces(MediaType.TEXT_HTML)
public class SpaFallbackResource {

    private static final String INDEX_RESOURCE = "META-INF/resources/index.html";

    @GET
    @Path("/login")
    public Response login() {
        return index();
    }

    @GET
    @Path("/app")
    public Response appRoot() {
        return index();
    }

    @GET
    @Path("/app/{path: .*}")
    public Response appRoute(@PathParam("path") String path) {
        if (hasFileExtension(path)) {
            throw new NotFoundException();
        }
        return index();
    }

    private static Response index() {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        try (var input = classLoader.getResourceAsStream(INDEX_RESOURCE)) {
            if (input == null) {
                throw new NotFoundException();
            }
            return Response.ok(input.readAllBytes(), MediaType.TEXT_HTML_TYPE).build();
        } catch (IOException error) {
            throw new InternalServerErrorException();
        }
    }

    private static boolean hasFileExtension(String path) {
        int lastSlash = path.lastIndexOf('/');
        String lastSegment = path.substring(lastSlash + 1);
        return lastSegment.contains(".");
    }
}
