package com.cadence.api.tasks;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.cadence.api.common.DateOnly;
import com.cadence.api.common.IdGenerator;
import com.cadence.api.error.ApiException;
import com.cadence.api.security.Authenticated;
import com.cadence.api.security.CurrentUser;
import com.cadence.api.tasks.TaskModels.CompleteResult;
import com.cadence.api.tasks.TaskModels.CreateTaskValues;
import com.cadence.api.tasks.TaskModels.ReorderInput;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import jakarta.inject.Inject;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

@Path("/api/tasks")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class TaskResource {

    private static final String INVALID_QUERY = "Invalid task query";
    private static final String INVALID_PAYLOAD = "Invalid task payload";
    private static final String INVALID_REORDER = "Invalid reorder payload";
    private static final Set<String> QUERY_FIELDS = Set.of("view", "listId", "date");
    private static final Set<String> VIEWS = Set.of("inbox", "today", "upcoming");

    private final TaskService service;
    private final TaskInputValidator validator;
    private final ObjectReader payloadReader;
    private final CurrentUser currentUser;
    private final String timeZone;
    private final Clock clock;
    private final IdGenerator ids;

    @Inject
    public TaskResource(
            TaskService service,
            ObjectMapper objectMapper,
            CurrentUser currentUser,
            @ConfigProperty(name = "cadence.app.timezone") String timeZone) {
        this(service, objectMapper, currentUser, timeZone, Clock.systemUTC(), new IdGenerator());
    }

    TaskResource(
            TaskService service,
            ObjectMapper objectMapper,
            CurrentUser currentUser,
            String timeZone,
            Clock clock,
            IdGenerator ids) {
        this.service = service;
        this.validator = new TaskInputValidator();
        this.payloadReader = objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.currentUser = currentUser;
        this.timeZone = timeZone;
        this.clock = clock;
        this.ids = ids;
    }

    @GET
    public Map<String, Object> list(
            @Context UriInfo uriInfo,
            @QueryParam("view") String view,
            @QueryParam("listId") String listId,
            @QueryParam("date") String date) {
        validateQuery(uriInfo, view, listId, date);
        return Map.of("tasks", service.list(currentUser.userId(), view, listId, date, timeZone).tasks());
    }

    @POST
    public Response create(String body) {
        CreateTaskInput input;
        try {
            input = validator.validate(readPayload(body, INVALID_PAYLOAD));
        } catch (IllegalArgumentException error) {
            throw new ApiException(400, INVALID_PAYLOAD);
        }

        String id = ids.create("task");
        Instant now = clock.instant();
        service.create(new CreateTaskValues(
                id,
                currentUser.userId(),
                input.listId(),
                input.sectionId(),
                input.title(),
                input.notes(),
                input.priority(),
                input.dueDate(),
                input.reminderAt(),
                clock.millis(),
                now.toString()));
        return Response.status(Response.Status.CREATED).entity(Map.of("id", id)).build();
    }

    @POST
    @Path("/reorder")
    public Map<String, Object> reorder(String body) {
        ReorderInput input;
        try {
            JsonNode payload = readPayload(body, INVALID_REORDER);
            if (!payload.has("listId") || !payload.has("sectionId") || !payload.has("orderedTaskIds")) {
                throw new IllegalArgumentException("Missing reorder field");
            }
            String listId = nullableNonEmptyText(payload.get("listId"));
            String sectionId = nullableNonEmptyText(payload.get("sectionId"));
            JsonNode idsNode = payload.get("orderedTaskIds");
            if (!idsNode.isArray() || idsNode.isEmpty()) {
                throw new IllegalArgumentException("Invalid orderedTaskIds");
            }
            List<String> orderedTaskIds = new ArrayList<>();
            for (JsonNode idNode : idsNode) {
                if (!idNode.isTextual() || idNode.textValue().isEmpty()) {
                    throw new IllegalArgumentException("Invalid orderedTaskIds");
                }
                orderedTaskIds.add(idNode.textValue());
            }
            input = new ReorderInput(listId, sectionId, orderedTaskIds);
        } catch (ApiException error) {
            throw error;
        } catch (IllegalArgumentException error) {
            throw new ApiException(400, INVALID_REORDER);
        }

        service.reorder(currentUser.userId(), input, clock.instant().toString());
        return Map.of("ok", true);
    }

    @GET
    @Path("/{id}")
    public Map<String, Object> detail(@PathParam("id") String id) {
        return Map.of("task", service.requireTask(currentUser.userId(), id));
    }

    @POST
    @Path("/{id}/complete")
    public CompleteResult complete(@PathParam("id") String id) {
        Instant now = clock.instant();
        return service.complete(
                currentUser.userId(),
                id,
                ids.create("task"),
                now.toString(),
                clock.millis(),
                timeZone);
    }

    @POST
    @Path("/{id}/reopen")
    public Map<String, Object> reopen(@PathParam("id") String id) {
        service.reopen(currentUser.userId(), id, clock.instant().toString());
        return Map.of("ok", true);
    }

    @DELETE
    @Path("/{id}")
    public Map<String, Object> delete(@PathParam("id") String id) {
        service.softDelete(currentUser.userId(), id, clock.instant().toString());
        return Map.of("ok", true);
    }

    private static void validateQuery(UriInfo uriInfo, String view, String listId, String date) {
        var queryParameters = uriInfo.getQueryParameters();
        if (!QUERY_FIELDS.containsAll(queryParameters.keySet())) {
            throw new ApiException(400, INVALID_QUERY);
        }
        if (queryParameters.containsKey("view") && (view == null || view.isEmpty())) {
            throw new ApiException(400, INVALID_QUERY);
        }
        if (queryParameters.containsKey("listId") && (listId == null || listId.isEmpty())) {
            throw new ApiException(400, INVALID_QUERY);
        }
        if (queryParameters.containsKey("date") && (date == null || date.isEmpty())) {
            throw new ApiException(400, INVALID_QUERY);
        }
        if (view != null && !VIEWS.contains(view)) {
            throw new ApiException(400, INVALID_QUERY);
        }
        if (date != null && !DateOnly.isValid(date)) {
            throw new ApiException(400, INVALID_QUERY);
        }
        if ("inbox".equals(view) && listId != null) {
            throw new ApiException(400, INVALID_QUERY);
        }
    }

    private JsonNode readPayload(String body, String errorMessage) {
        try {
            JsonNode payload = payloadReader.readTree(body);
            if (payload == null || !payload.isObject()) {
                throw new ApiException(400, errorMessage);
            }
            return payload;
        } catch (ApiException error) {
            throw error;
        } catch (Exception error) {
            throw new ApiException(400, errorMessage);
        }
    }

    private static String nullableNonEmptyText(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual() || value.textValue().isEmpty()) {
            throw new IllegalArgumentException("Expected null or non-empty text");
        }
        return value.textValue();
    }
}
