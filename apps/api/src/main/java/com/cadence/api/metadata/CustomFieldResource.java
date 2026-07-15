package com.cadence.api.metadata;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.cadence.api.common.EcmaScriptStrings;
import com.cadence.api.common.IdGenerator;
import com.cadence.api.error.ApiException;
import com.cadence.api.metadata.CustomFieldRepository.CustomFieldRow;
import com.cadence.api.metadata.CustomFieldRepository.DeleteResult;
import com.cadence.api.metadata.CustomFieldRepository.FieldListResult;
import com.cadence.api.metadata.CustomFieldRepository.UpdateResult;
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
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

@Path("/api/custom-fields")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class CustomFieldResource {

    private static final String INVALID_FIELD = "Invalid custom field payload";
    private static final Set<String> FIELD_TYPES = Set.of(
            "text", "date", "single_select", "number", "boolean");

    private final CustomFieldRepository repository;
    private final ObjectReader payloadReader;
    private final ObjectMapper objectMapper;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final IdGenerator ids;

    @Inject
    public CustomFieldResource(
            CustomFieldRepository repository,
            ObjectMapper objectMapper,
            CurrentUser currentUser) {
        this(repository, objectMapper, currentUser, Clock.systemUTC(), new IdGenerator());
    }

    CustomFieldResource(
            CustomFieldRepository repository,
            ObjectMapper objectMapper,
            CurrentUser currentUser,
            Clock clock,
            IdGenerator ids) {
        this.repository = repository;
        this.payloadReader = MetadataSupport.strictReader(objectMapper);
        this.objectMapper = objectMapper;
        this.currentUser = currentUser;
        this.clock = clock;
        this.ids = ids;
    }

    @GET
    public Map<String, Object> list(@QueryParam("listId") String listId) {
        if (listId == null || listId.isEmpty()) {
            throw new ApiException(400, "listId is required");
        }

        FieldListResult result = repository.findByActiveList(currentUser.userId(), listId);
        if (!result.listFound()) {
            throw new ApiException(404, "List not found");
        }
        return Map.of("customFields", result.customFields());
    }

    @POST
    public Response create(String body) {
        CreatePayload payload = createPayload(body);
        String userId = currentUser.userId();
        if (!repository.activeListExists(userId, payload.listId())) {
            throw new ApiException(404, "List not found");
        }
        String optionsJson = normalizeOptions(payload.type(), payload.options());
        String id = ids.create("field");
        long sortOrder = clock.millis();
        String now = MetadataSupport.now(clock);

        if (!repository.insert(new CustomFieldRow(
                id,
                userId,
                payload.listId(),
                payload.name(),
                payload.type(),
                optionsJson,
                sortOrder,
                now,
                now))) {
            throw new ApiException(404, "List not found");
        }
        return Response.status(Response.Status.CREATED).entity(Map.of("id", id)).build();
    }

    @PATCH
    @Path("/{id}")
    public Map<String, Object> update(@PathParam("id") String id, String body) {
        UpdatePayload payload = updatePayload(body);
        String userId = currentUser.userId();
        if (!repository.activeFieldExists(userId, id)) {
            throw new ApiException(404, "Custom field not found");
        }
        String optionsJson = normalizeOptions(payload.type(), payload.options());

        UpdateResult result = repository.update(
                userId,
                id,
                payload.name(),
                payload.type(),
                optionsJson,
                MetadataSupport.now(clock));
        if (result == UpdateResult.NOT_FOUND) {
            throw new ApiException(404, "Custom field not found");
        }
        if (result == UpdateResult.TYPE_IN_USE) {
            throw new ApiException(409, "Custom field type cannot be changed while values exist");
        }
        return Map.of("ok", true);
    }

    @DELETE
    @Path("/{id}")
    public Map<String, Object> delete(@PathParam("id") String id) {
        DeleteResult result = repository.delete(currentUser.userId(), id);
        if (result == DeleteResult.NOT_FOUND) {
            throw new ApiException(404, "Custom field not found");
        }
        if (result == DeleteResult.IN_USE) {
            throw new ApiException(409, "Custom field is in use");
        }
        return Map.of("ok", true);
    }

    private CreatePayload createPayload(String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_FIELD);
        String listId = MetadataSupport.text(payload, "listId", INVALID_FIELD);
        String name = MetadataSupport.trimmedText(payload, "name", 80, INVALID_FIELD);
        String type = fieldType(payload);
        return new CreatePayload(listId, name, type, options(payload));
    }

    private UpdatePayload updatePayload(String body) {
        JsonNode payload = MetadataSupport.objectPayload(payloadReader, body, INVALID_FIELD);
        String name = MetadataSupport.trimmedText(payload, "name", 80, INVALID_FIELD);
        String type = fieldType(payload);
        return new UpdatePayload(name, type, options(payload));
    }

    private static String fieldType(JsonNode payload) {
        JsonNode type = payload.get("type");
        if (type == null || !type.isTextual() || !FIELD_TYPES.contains(type.textValue())) {
            throw MetadataSupport.invalid(INVALID_FIELD);
        }
        return type.textValue();
    }

    private static OptionsInput options(JsonNode payload) {
        if (!payload.has("options")) {
            return new OptionsInput(false, List.of());
        }
        JsonNode options = payload.get("options");
        if (options == null || !options.isArray()) {
            throw MetadataSupport.invalid(INVALID_FIELD);
        }

        List<String> values = new ArrayList<>(options.size());
        for (JsonNode option : options) {
            if (!option.isTextual()) {
                throw MetadataSupport.invalid(INVALID_FIELD);
            }
            String normalized = EcmaScriptStrings.trim(option.textValue());
            if (normalized.isEmpty() || normalized.length() > 80) {
                throw MetadataSupport.invalid(INVALID_FIELD);
            }
            values.add(normalized);
        }
        return new OptionsInput(true, List.copyOf(values));
    }

    private String normalizeOptions(String type, OptionsInput options) {
        if (!type.equals("single_select")) {
            if (options.present() && !options.values().isEmpty()) {
                throw new ApiException(400, "Only single_select custom fields can define options");
            }
            return null;
        }
        if (!options.present() || options.values().isEmpty()) {
            throw new ApiException(400, "single_select custom fields require at least one option");
        }
        return objectMapper.valueToTree(options.values()).toString();
    }

    private record CreatePayload(String listId, String name, String type, OptionsInput options) {
    }

    private record UpdatePayload(String name, String type, OptionsInput options) {
    }

    private record OptionsInput(boolean present, List<String> values) {
    }
}
