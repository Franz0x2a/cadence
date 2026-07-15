package com.cadence.api.metadata;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import com.cadence.api.common.IdGenerator;
import com.cadence.api.error.ApiException;
import com.cadence.api.metadata.SectionRepository.ReorderResult;
import com.cadence.api.metadata.SectionRepository.SectionRow;
import com.cadence.api.security.Authenticated;
import com.cadence.api.security.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PATCH;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/api/sections")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class SectionResource {

    private static final String INVALID_SECTION = "Invalid section payload";
    private static final String INVALID_REORDER = "Invalid reorder payload";

    private final SectionRepository repository;
    private final ObjectReader payloadReader;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final IdGenerator ids;

    @Inject
    public SectionResource(SectionRepository repository, ObjectMapper objectMapper, CurrentUser currentUser) {
        this(repository, objectMapper, currentUser, Clock.systemUTC(), new IdGenerator());
    }

    SectionResource(
            SectionRepository repository,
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
    public Map<String, Object> list(@QueryParam("listId") String listId) {
        if (listId == null || listId.isEmpty()) {
            throw new ApiException(400, "listId is required");
        }
        String userId = currentUser.userId();
        requireActiveList(userId, listId);
        return Map.of("sections", repository.findByList(userId, listId));
    }

    @POST
    public Response create(String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_SECTION);
        String listId = MetadataSupport.text(payload, "listId", INVALID_SECTION);
        String name = MetadataSupport.trimmedText(payload, "name", 120, INVALID_SECTION);
        String userId = currentUser.userId();

        String id = ids.create("sec");
        String now = MetadataSupport.now(clock);
        if (!repository.insert(new SectionRow(id, userId, listId, name, clock.millis(), now, now))) {
            throw new ApiException(404, "List not found");
        }
        return Response.status(Response.Status.CREATED).entity(Map.of("id", id)).build();
    }

    @PATCH
    @Path("/{id}")
    public Map<String, Object> update(@PathParam("id") String id, String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_SECTION);
        String name = MetadataSupport.trimmedText(payload, "name", 120, INVALID_SECTION);
        String userId = currentUser.userId();
        if (!repository.updateName(userId, id, name, MetadataSupport.now(clock))) {
            throw new ApiException(404, "Section not found");
        }
        return Map.of("ok", true);
    }

    @POST
    @Path("/reorder")
    public Map<String, Object> reorder(String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_REORDER);
        String listId = MetadataSupport.text(payload, "listId", INVALID_REORDER);
        List<String> ids = MetadataSupport.ids(payload, INVALID_REORDER);
        if (MetadataSupport.hasDuplicates(ids)) {
            throw new ApiException(400, "Duplicate ids are not allowed");
        }

        ReorderResult result = repository.reorder(currentUser.userId(), listId, ids, MetadataSupport.now(clock));
        if (result == ReorderResult.LIST_NOT_FOUND) {
            throw new ApiException(404, "List not found");
        }
        if (result == ReorderResult.INVALID_SECTIONS) {
            throw new ApiException(400, "One or more sections do not belong to the current user");
        }
        return Map.of("ok", true);
    }

    private void requireActiveList(String userId, String listId) {
        if (!repository.activeListExists(userId, listId)) {
            throw new ApiException(404, "List not found");
        }
    }
}
