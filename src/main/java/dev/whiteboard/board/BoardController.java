package dev.whiteboard.board;

import java.security.Principal;
import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletResponse;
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
import tools.jackson.databind.json.JsonMapper;

@RestController
class BoardController {

    private final BoardEventStore events;
    private final JsonMapper json;

    BoardController(BoardEventStore events, JsonMapper json) {
        this.events = events;
        this.json = json;
    }

    @PostMapping("/boards/{boardId}/strokes")
    @ResponseStatus(HttpStatus.CREATED)
    StrokeSaved saveStroke(@PathVariable("boardId") UUID boardId, @RequestBody Stroke stroke,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey, Principal caller,
            CsrfToken csrfToken, HttpServletResponse response) {
        if (!stroke.isValid()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A stroke needs valid points, a color, and a positive width");
        }

        UUID requestKey = parseRequestKey(idempotencyKey);
        String payload = json.writeValueAsString(stroke);
        try {
            long sequence = events.appendStroke(boardId, caller.getName(), payload, requestKey)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Editor role required"));
            // Basic authentication can clear the token that arrived with the request.
            response.setHeader(csrfToken.getHeaderName(), csrfToken.getToken());
            return new StrokeSaved(sequence);
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found", exception);
        } catch (BoardEventStore.StrokeKeyConflictException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Idempotency-Key already belongs to a different stroke", exception);
        }
    }

    @GetMapping("/boards/{boardId}")
    BoardView loadBoard(@PathVariable("boardId") UUID boardId,
            @RequestParam(name = "atSequence", required = false) String atSequence, Principal caller,
            CsrfToken csrfToken, HttpServletResponse response) {
        Long cutoff = parseSequence(atSequence);
        BoardEventStore.BoardRead board = events.findBoardStrokes(boardId, caller.getName(), cutoff)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        if (!board.member()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Board membership required");
        }
        if (cutoff != null && cutoff > board.lastSequence()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board version not found");
        }

        List<Stroke> strokes = board.strokePayloads().stream()
                .map(payload -> json.readValue(payload, Stroke.class))
                .toList();
        // The client uses this token for its first stroke save.
        response.setHeader(csrfToken.getHeaderName(), csrfToken.getToken());
        return new BoardView(strokes);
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

    private Long parseSequence(String value) {
        if (value == null) {
            return null;
        }

        long sequence;
        try {
            sequence = Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "atSequence must be an integer", exception);
        }
        if (sequence < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "atSequence must be nonnegative");
        }
        return sequence;
    }

    private record Stroke(List<Point> points, String color, Double width) {

        boolean isValid() {
            return points != null && !points.isEmpty()
                    && points.stream().allMatch(point -> point != null && point.isValid())
                    && color != null && !color.isBlank()
                    && width != null && Double.isFinite(width) && width > 0;
        }
    }

    private record Point(Double x, Double y) {

        boolean isValid() {
            return x != null && y != null && Double.isFinite(x) && Double.isFinite(y);
        }
    }

    private record StrokeSaved(long sequence) {
    }

    private record BoardView(List<Stroke> strokes) {
    }
}
