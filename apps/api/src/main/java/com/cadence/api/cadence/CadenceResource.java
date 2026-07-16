package com.cadence.api.cadence;

import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.Set;

import com.cadence.api.cadence.CadenceRepository.CadencePatch;
import com.cadence.api.cadence.CadenceRepository.CadenceRow;
import com.cadence.api.cadence.CadenceRepository.CadenceUpsert;
import com.cadence.api.common.DateOnly;
import com.cadence.api.common.IdGenerator;
import com.cadence.api.error.ApiException;
import com.cadence.api.security.Authenticated;
import com.cadence.api.security.CurrentUser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/api/cadences")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class CadenceResource {

    private static final String INVALID_DATE = "Invalid cadence date";
    private static final String INVALID_PAYLOAD = "Invalid cadence payload";
    private static final Set<String> PAYLOAD_FIELDS = Set.of(
            "focusText", "energyLevel", "mood", "reviewText");
    private static final DateTimeFormatter ISO_MILLIS = new DateTimeFormatterBuilder()
            .appendInstant(3)
            .toFormatter();

    private final CadenceRepository repository;
    private final ObjectReader payloadReader;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final IdGenerator ids;

    @Inject
    public CadenceResource(CadenceRepository repository, ObjectMapper objectMapper, CurrentUser currentUser) {
        this(repository, objectMapper, currentUser, Clock.systemUTC(), new IdGenerator());
    }

    CadenceResource(
            CadenceRepository repository,
            ObjectMapper objectMapper,
            CurrentUser currentUser,
            Clock clock,
            IdGenerator ids) {
        this.repository = repository;
        this.payloadReader = objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.currentUser = currentUser;
        this.clock = clock;
        this.ids = ids;
    }

    @GET
    @Path("/{date}")
    public CadenceDateResponse get(@PathParam("date") String date) {
        requireDate(date);
        return new CadenceDateResponse(repository.find(currentUser.userId(), date).orElse(null), date);
    }

    @PUT
    @Path("/{date}")
    public CadenceResponse put(@PathParam("date") String date, String body) {
        requireDate(date);
        CadencePatch patch = parsePayload(body);
        String now = ISO_MILLIS.format(clock.instant().truncatedTo(ChronoUnit.MILLIS));
        CadenceRow cadence = repository.upsert(new CadenceUpsert(
                ids.create("cad"),
                currentUser.userId(),
                date,
                patch,
                now));
        return new CadenceResponse(cadence);
    }

    private CadencePatch parsePayload(String body) {
        JsonNode payload;
        try {
            payload = payloadReader.readTree(body);
        } catch (Exception error) {
            throw invalidPayload();
        }
        if (payload == null || !payload.isObject()) {
            throw invalidPayload();
        }
        payload.fieldNames().forEachRemaining(field -> {
            if (!PAYLOAD_FIELDS.contains(field)) {
                throw invalidPayload();
            }
        });

        boolean focusTextPresent = payload.has("focusText");
        boolean energyLevelPresent = payload.has("energyLevel");
        boolean moodPresent = payload.has("mood");
        boolean reviewTextPresent = payload.has("reviewText");
        return new CadencePatch(
                focusTextPresent,
                nullableText(payload.get("focusText"), 2000),
                energyLevelPresent,
                nullableEnergy(payload.get("energyLevel")),
                moodPresent,
                nullableText(payload.get("mood"), 100),
                reviewTextPresent,
                nullableText(payload.get("reviewText"), 10_000));
    }

    private static String nullableText(JsonNode value, int maxLength) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual() || value.textValue().length() > maxLength) {
            throw invalidPayload();
        }
        return value.textValue();
    }

    private static Integer nullableEnergy(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isNumber()) {
            throw invalidPayload();
        }
        double number = value.doubleValue();
        if (!Double.isFinite(number) || number != Math.rint(number) || number < 1 || number > 5) {
            throw invalidPayload();
        }
        return (int) number;
    }

    private static void requireDate(String date) {
        if (!DateOnly.isValid(date)) {
            throw new ApiException(400, INVALID_DATE);
        }
    }

    private static ApiException invalidPayload() {
        return new ApiException(400, INVALID_PAYLOAD);
    }

    public record CadenceDateResponse(CadenceRow cadence, String date) {
    }

    public record CadenceResponse(CadenceRow cadence) {
    }
}
