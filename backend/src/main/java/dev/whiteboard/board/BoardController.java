package dev.whiteboard.board;

import java.security.Principal;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.Supplier;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.env.Environment;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.WebUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
class BoardController {

    private final BoardEventStore events;
    private final JsonMapper json;
    private final boolean presenceEnabled;

    BoardController(BoardEventStore events, JsonMapper json, Environment environment) {
        this.events = events;
        this.json = json;
        this.presenceEnabled = environment.matchesProfiles("redis");
    }

    @PostMapping("/boards/{boardId}/strokes")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Save a stroke",
            description = "Requires an editor. Repeating the same board, user, stroke, and key returns the original sequence.",
            parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true,
                    description = "Token from a board read or successful write in the same browser session.",
                    schema = @Schema(type = "string")),
            responses = {
                @ApiResponse(responseCode = "429", description = "New write budget exhausted",
                        headers = @Header(name = "Retry-After", description = "Seconds before retrying",
                                schema = @Schema(type = "integer")), content = @Content),
                @ApiResponse(responseCode = "201", description = "Saved or previously accepted keyed stroke",
                        headers = @Header(name = "X-CSRF-TOKEN", description = "Token for the next write",
                                schema = @Schema(type = "string")),
                        content = @Content(mediaType = "application/json",
                                schema = @Schema(implementation = StrokeSaved.class))),
                @ApiResponse(responseCode = "400", description = "Invalid board ID, stroke, or idempotency key",
                        content = @Content),
                @ApiResponse(responseCode = "401", description = "Missing or invalid credentials", content = @Content),
                @ApiResponse(responseCode = "403", description = "Owner or editor role and valid CSRF token required",
                        content = @Content),
                @ApiResponse(responseCode = "404", description = "Board not found", content = @Content),
                @ApiResponse(responseCode = "409", description = "Key was used for a different board action",
                        content = @Content)
            })
    StrokeSaved saveStroke(@PathVariable("boardId") UUID boardId, @RequestBody Stroke stroke,
            @Parameter(description = "Optional UUID identifying one intended save for this board and user.",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey, Principal caller,
            @Parameter(hidden = true) CsrfToken csrfToken, HttpServletResponse response) {
        if (!stroke.isValid()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A stroke needs valid points, a color, and a positive width");
        }

        UUID requestKey = parseRequestKey(idempotencyKey);
        String payload = json.writeValueAsString(stroke);
        return new StrokeSaved(append(() -> events.appendStroke(boardId, caller.getName(), payload, requestKey),
                csrfToken, response));
    }

    @PostMapping("/boards/{boardId}/clear")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Clear the live board",
            description = "Appends one BoardCleared event. Earlier versions remain available. An editor can retry "
                    + "with the same key to get the original sequence without clearing newer strokes.",
            parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true,
                    description = "Token from a board read or successful write in the same browser session.",
                    schema = @Schema(type = "string")),
            responses = {
                @ApiResponse(responseCode = "429", description = "New write budget exhausted",
                        headers = @Header(name = "Retry-After", description = "Seconds before retrying",
                                schema = @Schema(type = "integer")), content = @Content),
                @ApiResponse(responseCode = "201", description = "Committed or previously accepted clear",
                        headers = @Header(name = "X-CSRF-TOKEN", description = "Token for the next write",
                                schema = @Schema(type = "string")),
                        content = @Content(mediaType = "application/json",
                                schema = @Schema(implementation = BoardCleared.class))),
                @ApiResponse(responseCode = "400", description = "Invalid board ID or missing or invalid key",
                        content = @Content),
                @ApiResponse(responseCode = "401", description = "Missing or invalid credentials", content = @Content),
                @ApiResponse(responseCode = "403", description = "Owner or editor role and valid CSRF token required",
                        content = @Content),
                @ApiResponse(responseCode = "404", description = "Board not found", content = @Content),
                @ApiResponse(responseCode = "409", description = "Key was used for a different board action",
                        content = @Content)
            })
    BoardCleared clearBoard(@PathVariable("boardId") UUID boardId,
            @Parameter(description = "UUID identifying one intended clear for this board and user.",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestHeader("Idempotency-Key") String idempotencyKey, Principal caller,
            @Parameter(hidden = true) CsrfToken csrfToken, HttpServletResponse response) {
        UUID requestKey = parseRequestKey(idempotencyKey);
        return new BoardCleared(append(() -> events.appendClear(boardId, caller.getName(), requestKey),
                csrfToken, response));
    }

    @PostMapping("/boards/{boardId}/shape-edits")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create, move, delete, fill, or rotate a board object",
            description = "Requires CSRF and a UUID idempotency key. Moves set an absolute world position. "
                    + "Fill and rotation edits apply to rectangles, ellipses, and diamonds.",
            parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true),
            responses = {@ApiResponse(responseCode = "429", description = "New write budget exhausted",
                    headers = @Header(name = "Retry-After", description = "Seconds before retrying",
                            schema = @Schema(type = "integer")), content = @Content),
                    @ApiResponse(responseCode = "201", description = "Committed sequence or original receipt"),
                    @ApiResponse(responseCode = "400", description = "Invalid object command or missing key"),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Editor or owner access required"),
                    @ApiResponse(responseCode = "404", description = "Unknown board"),
                    @ApiResponse(responseCode = "409", description = "Unavailable object or conflicting key")})
    StrokeSaved shapeEdit(@PathVariable("boardId") UUID boardId, @RequestBody ShapeEdit edit,
            @RequestHeader("Idempotency-Key") String idempotencyKey, Principal caller,
            @Parameter(hidden = true) CsrfToken csrfToken, HttpServletResponse response) {
        UUID key = parseRequestKey(idempotencyKey);
        final JsonNode payload;
        try {
            payload = edit.payload(json);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        }
        return new StrokeSaved(append(() -> events.appendShapeEdit(boardId, caller.getName(), edit.type(), payload, key),
                csrfToken, response));
    }

    @PostMapping("/boards/{boardId}/undo")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Undo the caller's latest action on this board",
            parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true),
            responses = {@ApiResponse(responseCode = "429", description = "New write budget exhausted",
                    headers = @Header(name = "Retry-After", description = "Seconds before retrying",
                            schema = @Schema(type = "integer")), content = @Content),
                    @ApiResponse(responseCode = "201", description = "Committed sequence or original receipt"),
                    @ApiResponse(responseCode = "400", description = "Invalid idempotency key"),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Editor or owner access required"),
                    @ApiResponse(responseCode = "404", description = "Unknown board"),
                    @ApiResponse(responseCode = "409", description = "Unavailable undo or conflicting key")})
    StrokeSaved undo(@PathVariable("boardId") UUID boardId, @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal caller, @Parameter(hidden = true) CsrfToken csrfToken, HttpServletResponse response) {
        return new StrokeSaved(append(() -> events.compensate(boardId, caller.getName(), false,
                parseRequestKey(idempotencyKey)), csrfToken, response));
    }

    @PostMapping("/boards/{boardId}/redo")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Redo the caller's latest undone action on this board",
            parameters = @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true),
            responses = {@ApiResponse(responseCode = "429", description = "New write budget exhausted",
                    headers = @Header(name = "Retry-After", description = "Seconds before retrying",
                            schema = @Schema(type = "integer")), content = @Content),
                    @ApiResponse(responseCode = "201", description = "Committed sequence or original receipt"),
                    @ApiResponse(responseCode = "400", description = "Invalid idempotency key"),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Editor or owner access required"),
                    @ApiResponse(responseCode = "404", description = "Unknown board"),
                    @ApiResponse(responseCode = "409", description = "Unavailable redo or conflicting key")})
    StrokeSaved redo(@PathVariable("boardId") UUID boardId, @RequestHeader("Idempotency-Key") String idempotencyKey,
            Principal caller, @Parameter(hidden = true) CsrfToken csrfToken, HttpServletResponse response) {
        return new StrokeSaved(append(() -> events.compensate(boardId, caller.getName(), true,
                parseRequestKey(idempotencyKey)), csrfToken, response));
    }

    @GetMapping("/boards/{boardId}/activity")
    @Operation(summary = "List committed board activity from newest to oldest",
            responses = {@ApiResponse(responseCode = "200", description = "Up to 50 activity entries and an exclusive cursor"),
                    @ApiResponse(responseCode = "400", description = "Invalid cursor"),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Board membership required"),
                    @ApiResponse(responseCode = "404", description = "Unknown board")})
    ActivityRead activity(@PathVariable("boardId") UUID boardId,
            @RequestParam(name = "beforeSequence", required = false) String beforeSequence, Principal caller) {
        Long before = beforeSequence == null ? null : parseSequence(beforeSequence, "beforeSequence");
        var page = events.activity(boardId, caller.getName(), before)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        if (page.role() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Board membership required");
        }
        return new ActivityRead(page.entries(), page.nextBeforeSequence());
    }

    record ActivityRead(List<BoardEventStore.ActivityEntry> entries, Long nextBeforeSequence) { }

    private long append(Supplier<OptionalLong> write, CsrfToken csrfToken, HttpServletResponse response) {
        try {
            long sequence = write.get()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Owner or editor role required"));
            response.setHeader(csrfToken.getHeaderName(), csrfToken.getToken());
            return sequence;
        } catch (BoardWriteLimits.Exceeded exception) {
            response.setHeader("Retry-After", Long.toString(exception.retryAfter()));
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, exception.getMessage(), exception);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found", exception);
        } catch (BoardEventStore.ShapeConflictException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage(), exception);
        } catch (BoardEventStore.EventKeyConflictException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Idempotency-Key already belongs to a different board action", exception);
        }
    }

    @GetMapping("/boards/{boardId}")
    @Operation(summary = "Read the latest or a historical board",
            description = "Returns the drawing in painting order and a compatible strokes view. Owners, editors, and viewers can read.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Board at the requested version",
                        headers = {
                            @Header(name = "X-CSRF-TOKEN", description = "Token to use with the CSRF cookie",
                                    schema = @Schema(type = "string")),
                            @Header(name = "X-BOARD-PRESENCE", description = "Whether live presence is enabled",
                                    schema = @Schema(type = "boolean"))
                        },
                        content = @Content(mediaType = "application/json",
                                schema = @Schema(implementation = BoardView.class))),
                @ApiResponse(responseCode = "400", description = "Invalid board ID or version", content = @Content),
                @ApiResponse(responseCode = "401", description = "Missing or invalid credentials", content = @Content),
                @ApiResponse(responseCode = "403", description = "Board membership required", content = @Content),
                @ApiResponse(responseCode = "404", description = "Board or version not found", content = @Content)
            })
    BoardView loadBoard(@PathVariable("boardId") UUID boardId,
            @Parameter(description = "Inclusive historical cutoff. Zero is empty. Omit to read the latest version.",
                    schema = @Schema(type = "integer", format = "int64", minimum = "0", example = "2"))
            @RequestParam(name = "atSequence", required = false) String atSequence, Principal caller,
            @Parameter(hidden = true) CsrfToken csrfToken, HttpServletResponse response) {
        Long cutoff = atSequence == null ? null : parseSequence(atSequence, "atSequence");
        BoardEventStore.BoardRead board = events.findBoardStrokes(boardId, caller.getName(), cutoff)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        if (board.role() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Board membership required");
        }
        if (board.displayedSequence() > board.headSequence()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board version not found");
        }

        List<Stroke> strokes = board.strokePayloads().stream()
                .map(payload -> json.readValue(payload, Stroke.class))
                .toList();
        // The client uses this token for its first stroke save.
        response.setHeader(csrfToken.getHeaderName(), csrfToken.getToken());
        response.setHeader("X-BOARD-PRESENCE", Boolean.toString(presenceEnabled));
        return new BoardView(strokes, board.shapes(), board.name(), board.role(), board.headSequence(), board.displayedSequence(), board.clearSequences(),
                board.parentBoardId(), board.forkedAtSequence());
    }

    @GetMapping("/boards/{boardId}/catch-up")
    @Operation(summary = "Read committed board events after a sequence",
            description = "Board members can read up to 100 events in ascending sequence. The head and page "
                    + "come from the same database view. A cursor at the head returns an empty page.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Committed head and event page",
                        headers = {
                                @Header(name = "X-BOARD-ROLE", description = "Current board membership role",
                                        schema = @Schema(type = "string", allowableValues = {"OWNER", "EDITOR", "VIEWER"})),
                                @Header(name = "X-CSRF-TOKEN", description = "Token for an existing CSRF cookie",
                                        schema = @Schema(type = "string"))
                        },
                        content = @Content(mediaType = "application/json",
                                schema = @Schema(implementation = CatchUpPage.class))),
                @ApiResponse(responseCode = "400", description = "Missing or invalid cursor or board ID",
                        content = @Content),
                @ApiResponse(responseCode = "401", description = "Missing or invalid credentials", content = @Content),
                @ApiResponse(responseCode = "403", description = "Board membership required", content = @Content),
                @ApiResponse(responseCode = "404", description = "Board not found or cursor exceeds the head",
                        content = @Content)
            })
    CatchUpPage catchUp(@PathVariable("boardId") UUID boardId,
            @Parameter(description = "Exclusive cursor. Use zero to start at the first event.",
                    schema = @Schema(type = "integer", format = "int64", minimum = "0", example = "0"))
            @RequestParam("afterSequence") String afterSequence, Principal caller,
            @Parameter(hidden = true) CsrfToken csrfToken, HttpServletRequest request, HttpServletResponse response) {
        long cursor = parseSequence(afterSequence, "afterSequence");
        BoardEventStore.EventPage page = events.findEventsAfter(boardId, caller.getName(), cursor)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        if (page.role() == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Board membership required");
        }
        if (cursor > page.headSequence()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board version not found");
        }
        response.setHeader("X-BOARD-ROLE", page.role());
        // A client that only reads events does not need a CSRF cookie.
        if (WebUtils.getCookie(request, "WB_CSRF") != null) {
            response.setHeader(csrfToken.getHeaderName(), csrfToken.getToken());
        }
        return new CatchUpPage(page.headSequence(), page.events().stream()
                .map(event -> new CatchUpEvent(event.sequence(), event.type(), json.readTree(event.payload()),
                        event.schemaVersion() == 1 ? null : event.schemaVersion()))
                .toList());
    }

    private UUID parseRequestKey(String value) {
        if (value == null) {
            return null;
        }

        try {
            UUID key = UUID.fromString(value);
            if (key.toString().equalsIgnoreCase(value)) {
                return key;
            }
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a UUID", exception);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a UUID");
    }

    private long parseSequence(String value, String parameter) {
        long sequence;
        try {
            sequence = Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, parameter + " must be an integer", exception);
        }
        if (sequence < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, parameter + " must be nonnegative");
        }
        return sequence;
    }

    @Schema(requiredProperties = {"points", "color", "width"})
    private record Stroke(@ArraySchema(minItems = 1) List<Point> points,
            @Schema(description = "Nonblank color string.", example = "#0000ff") String color,
            @Schema(description = "Finite positive stroke width in board units.", example = "4") Double width) {

        boolean isValid() {
            return points != null && !points.isEmpty()
                    && points.stream().allMatch(point -> point != null && point.isValid())
                    && color != null && !color.isBlank()
                    && width != null && Double.isFinite(width) && width > 0;
        }
    }

    @Schema(requiredProperties = {"x", "y"})
    private record Point(@Schema(example = "10") Double x, @Schema(example = "20") Double y) {

        boolean isValid() {
            return x != null && y != null && Double.isFinite(x) && Double.isFinite(y);
        }
    }

    private record StrokeSaved(@Schema(description = "Committed sequence of the stroke.", example = "3") long sequence) {
    }

    private record BoardCleared(@Schema(description = "Committed sequence of the clear.", example = "4") long sequence) {
    }

    @Schema(requiredProperties = {"headSequence", "events"})
    private record CatchUpPage(@Schema(description = "Latest committed sequence in this read.") long headSequence,
            @ArraySchema(maxItems = BoardEventStore.CATCH_UP_PAGE_SIZE) List<CatchUpEvent> events) {
    }

    @Schema(requiredProperties = {"sequence", "type", "payload"})
    private record CatchUpEvent(long sequence,
            @Schema(allowableValues = {"StrokeAdded", "BoardCleared", "ShapeCreated", "ShapeMoved", "ShapeDeleted",
                    "ShapeFillChanged", "ShapeRotated", "ActionUndone", "ActionRedone"}) String type,
            @Schema(type = "object", description = "Payload for the named event and its schema version.")
            JsonNode payload,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Schema(description = "Omitted for schema 1. Shape edits use schema 2 and compensations use schema 3.")
            Integer schemaVersion) {
    }

    @Schema(requiredProperties = {"strokes", "shapes", "name", "role", "headSequence", "displayedSequence", "clearSequences",
        "parentBoardId", "forkedAtSequence"})
    private record BoardView(List<Stroke> strokes, List<BoardDrawing.Shape> shapes, String name,
            @Schema(allowableValues = {"OWNER", "EDITOR", "VIEWER"}, example = "VIEWER") String role,
            @Schema(description = "Latest committed sequence in this read.", example = "3") long headSequence,
            @Schema(description = "Version of the returned strokes.", example = "2") long displayedSequence,
            @ArraySchema(arraySchema = @Schema(description = "Clear versions through the committed head."))
            List<Long> clearSequences,
            @Schema(nullable = true, description = "Source board ID when the caller can read the parent.") UUID parentBoardId,
            @Schema(nullable = true, minimum = "0", description = "Inclusive source version when the parent is readable.")
            Long forkedAtSequence) {
    }
}
