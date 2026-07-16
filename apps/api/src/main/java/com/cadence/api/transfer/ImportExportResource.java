package com.cadence.api.transfer;

import java.util.Map;

import com.cadence.api.error.ApiException;
import com.cadence.api.security.Authenticated;
import com.cadence.api.security.CurrentUser;
import com.cadence.api.transfer.ImportExportService.ExportPayload;
import com.cadence.api.transfer.ImportExportService.ImportSummary;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@Path("/api")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
public class ImportExportResource {

    private final ImportExportService service;
    private final CurrentUser currentUser;
    private final ObjectReader payloadReader;

    @Inject
    public ImportExportResource(
            ImportExportService service,
            CurrentUser currentUser,
            ObjectMapper objectMapper) {
        this.service = service;
        this.currentUser = currentUser;
        this.payloadReader = objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @GET
    @Path("/export")
    public ExportPayload exportData() {
        return service.exportUserData(currentUser.userId());
    }

    @POST
    @Path("/import")
    public ImportResponse importData(String body) {
        JsonNode request;
        try {
            request = payloadReader.readTree(body);
        } catch (Exception error) {
            throw new ApiException(400, "Invalid import payload");
        }

        JsonNode overwrite = request == null || !request.isObject() ? null : request.get("overwrite");
        if (overwrite == null || !overwrite.isBoolean() || !overwrite.booleanValue()) {
            throw new ApiException(400, "Import overwrite confirmation is required");
        }

        ImportSummary result = service.importUserData(currentUser.userId(), request.get("payload"));
        return new ImportResponse(true, result.counts());
    }

    public record ImportResponse(boolean ok, Map<String, Integer> summary) {
    }
}
