package com.cadence.api.metadata;

import java.util.Map;

import com.cadence.api.common.IdGenerator;
import com.cadence.api.error.ApiException;
import com.cadence.api.metadata.TagRepository.DeleteResult;
import com.cadence.api.metadata.TagRepository.TagRow;
import com.cadence.api.security.Authenticated;
import com.cadence.api.security.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/api/tags")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class TagResource {

    private static final String INVALID_TAG = "Invalid tag payload";

    private final TagRepository repository;
    private final ObjectReader payloadReader;
    private final CurrentUser currentUser;
    private final IdGenerator ids;

    @Inject
    public TagResource(TagRepository repository, ObjectMapper objectMapper, CurrentUser currentUser) {
        this(repository, objectMapper, currentUser, new IdGenerator());
    }

    TagResource(
            TagRepository repository,
            ObjectMapper objectMapper,
            CurrentUser currentUser,
            IdGenerator ids) {
        this.repository = repository;
        this.payloadReader = MetadataSupport.strictReader(objectMapper);
        this.currentUser = currentUser;
        this.ids = ids;
    }

    @GET
    public Map<String, Object> list() {
        return Map.of("tags", repository.findByUser(currentUser.userId()));
    }

    @POST
    public Response create(String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_TAG);
        String name = MetadataSupport.trimmedText(payload, "name", 80, INVALID_TAG);
        String color = MetadataSupport.nullableText(payload, "color", 40, INVALID_TAG).value();
        String id = ids.create("tag");

        repository.insert(new TagRow(id, currentUser.userId(), name, color));
        return Response.status(Response.Status.CREATED).entity(Map.of("id", id)).build();
    }

    @PATCH
    @Path("/{id}")
    public Map<String, Object> update(@PathParam("id") String id, String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_TAG);
        String name = MetadataSupport.trimmedText(payload, "name", 80, INVALID_TAG);
        String color = MetadataSupport.nullableText(payload, "color", 40, INVALID_TAG).value();

        if (!repository.update(currentUser.userId(), id, name, color)) {
            throw new ApiException(404, "Tag not found");
        }
        return Map.of("ok", true);
    }

    @DELETE
    @Path("/{id}")
    public Map<String, Object> delete(@PathParam("id") String id) {
        DeleteResult result = repository.delete(currentUser.userId(), id);
        if (result == DeleteResult.NOT_FOUND) {
            throw new ApiException(404, "Tag not found");
        }
        if (result == DeleteResult.IN_USE) {
            throw new ApiException(409, "Tag is in use");
        }
        return Map.of("ok", true);
    }
}
