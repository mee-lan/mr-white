package dev.whiteboard.board;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

@RestController
class BoardForkController {

    private final BoardForkStore forks;

    BoardForkController(BoardForkStore forks) {
        this.forks = forks;
    }

    @PostMapping(path = "/boards/{boardId}/forks", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Create a fork from a board version",
            description = "Requires an editor. Copies events through the cutoff and returns a new board ID. "
                    + "Repeating the request can create another fork.",
            parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true,
                    description = "Token from a board read or successful write in the same browser session.",
                    schema = @Schema(type = "string")),
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ForkRequest.class))),
            responses = {
                @ApiResponse(responseCode = "201", description = "Fork created",
                        headers = {
                            @Header(name = "Location", description = "API path to read the fork",
                                    schema = @Schema(type = "string", example = "/boards/<fork-id>")),
                            @Header(name = "X-CSRF-TOKEN", description = "Token for the next write",
                                    schema = @Schema(type = "string"))
                        },
                        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                                schema = @Schema(implementation = ForkCreated.class))),
                @ApiResponse(responseCode = "400", description = "Invalid board ID or cutoff", content = @Content),
                @ApiResponse(responseCode = "401", description = "Missing or invalid credentials", content = @Content),
                @ApiResponse(responseCode = "403", description = "Owner or editor role and valid CSRF token required",
                        content = @Content),
                @ApiResponse(responseCode = "404", description = "Board or version not found", content = @Content)
            })
    ResponseEntity<ForkCreated> fork(@PathVariable("boardId") UUID parentId, @RequestBody JsonNode request,
            Principal caller, @Parameter(hidden = true) CsrfToken csrfToken) {
        JsonNode cutoff = request.path("atSequence");
        if (!cutoff.isIntegralNumber() || !cutoff.canConvertToLong() || cutoff.longValue() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "atSequence must be a nonnegative integer");
        }

        try {
            UUID forkId = forks.fork(parentId, cutoff.longValue(), caller.getName())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner or editor role required"));
            return ResponseEntity.created(URI.create("/boards/" + forkId))
                    .header(csrfToken.getHeaderName(), csrfToken.getToken())
                    .body(new ForkCreated(forkId));
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board or version not found", exception);
        }
    }

    // Document the shape of the JSON body while the handler validates the exact JSON number type.
    @Schema(requiredProperties = "atSequence")
    private record ForkRequest(@Schema(description = "Inclusive cutoff. Zero creates an empty fork.",
            minimum = "0", example = "2") long atSequence) {
    }

    private record ForkCreated(UUID boardId) {
    }
}
