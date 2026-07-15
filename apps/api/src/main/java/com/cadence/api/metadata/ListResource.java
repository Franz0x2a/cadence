package com.cadence.api.metadata;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import com.cadence.api.common.IdGenerator;
import com.cadence.api.error.ApiException;
import com.cadence.api.metadata.ListRepository.ListPatch;
import com.cadence.api.metadata.ListRepository.ListRow;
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

@Path("/api/lists")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class ListResource {

    private static final String INVALID_LIST = "Invalid list payload";
    private static final String INVALID_REORDER = "Invalid reorder payload";

    private final ListRepository repository;
    private final ObjectReader payloadReader;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final IdGenerator ids;

    @Inject
    public ListResource(ListRepository repository, ObjectMapper objectMapper, CurrentUser currentUser) {
        this(repository, objectMapper, currentUser, Clock.systemUTC(), new IdGenerator());
    }

    ListResource(
            ListRepository repository,
            ObjectMapper objectMapper,
            CurrentUser currentUser,
            Clock clock,
            IdGenerator ids) {
        this.repository = repository;
        this.payloadReader = MetadataSupport.strictReader(objectMapper);
        this.currentUser = currentUser;
        this.clock = clock;
        this.ids = ids;
    }

    @GET
    public Map<String, Object> list() {
        return Map.of("lists", repository.findActiveByUser(currentUser.userId()));
    }

    @POST
    public Response create(String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_LIST);
        String name = MetadataSupport.trimmedText(payload, "name", 120, INVALID_LIST);
        MetadataSupport.NullableText color = MetadataSupport.nullableText(payload, "color", 40, INVALID_LIST);
        String now = MetadataSupport.now(clock);
        String id = ids.create("list");

        repository.insert(new ListRow(
                id,
                currentUser.userId(),
                name,
                color.value(),
                clock.millis(),
                null,
                now,
                now));
        return Response.status(Response.Status.CREATED).entity(Map.of("id", id)).build();
    }

    @PATCH
    @Path("/{id}")
    public Map<String, Object> update(@PathParam("id") String id, String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_LIST);
        boolean updateName = payload.has("name");
        boolean updateColor = payload.has("color");
        if (!updateName && !updateColor) {
            throw MetadataSupport.invalid(INVALID_LIST);
        }
        String name = updateName ? MetadataSupport.trimmedText(payload, "name", 120, INVALID_LIST) : null;
        MetadataSupport.NullableText color = MetadataSupport.nullableText(payload, "color", 40, INVALID_LIST);
        String userId = currentUser.userId();
        requireActiveList(userId, id);

        repository.update(userId, id, new ListPatch(updateName, name, updateColor, color.value()),
                MetadataSupport.now(clock));
        return Map.of("ok", true);
    }

    @DELETE
    @Path("/{id}")
    public Map<String, Object> archive(@PathParam("id") String id) {
        String userId = currentUser.userId();
        requireActiveList(userId, id);
        repository.archive(userId, id, MetadataSupport.now(clock));
        return Map.of("ok", true);
    }

    @POST
    @Path("/reorder")
    public Map<String, Object> reorder(String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_REORDER);
        List<String> ids = MetadataSupport.ids(payload, INVALID_REORDER);
        if (MetadataSupport.hasDuplicates(ids)) {
            throw new ApiException(400, "Duplicate ids are not allowed");
        }
        if (!repository.reorder(currentUser.userId(), ids, MetadataSupport.now(clock))) {
            throw new ApiException(400, "One or more lists do not belong to the current user");
        }
        return Map.of("ok", true);
    }

    private void requireActiveList(String userId, String listId) {
        if (!repository.activeExists(userId, listId)) {
            throw new ApiException(404, "List not found");
        }
    }
}
