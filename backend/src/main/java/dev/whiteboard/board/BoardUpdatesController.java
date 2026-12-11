package dev.whiteboard.board;

import java.io.IOException;
import java.util.UUID;

import dev.whiteboard.security.AccountSessions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class BoardUpdatesController {

    private final BoardEventStore events;
    private final BoardUpdates updates;
    private final AccountSessions sessions;

    BoardUpdatesController(BoardEventStore events, BoardUpdates updates, AccountSessions sessions) {
        this.events = events;
        this.updates = updates;
        this.sessions = sessions;
    }

    @GetMapping(path = "/boards/{boardId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to board updates",
            description = "Streams ready, StrokeAdded, and BoardCleared events on this instance for up to five minutes. "
                    + "Use the catch-up endpoint to recover committed events after the last applied sequence.",
            responses = {
                @ApiResponse(responseCode = "200", description = "Server-sent events with the board sequence as the event ID.",
                        content = @Content(mediaType = MediaType.TEXT_EVENT_STREAM_VALUE,
                                schema = @Schema(type = "string"), examples = @ExampleObject(value = """
                                        event:ready
                                        data:connected

                                        id:1
                                        event:StrokeAdded
                                        data:{"points":[{"x":10,"y":10},{"x":10,"y":30}],"color":"#0000ff","width":4}

                                        id:2
                                        event:BoardCleared
                                        data:{}

                                        """))),
                @ApiResponse(responseCode = "400", description = "Invalid board ID", content = @Content),
                @ApiResponse(responseCode = "401", description = "Missing or invalid credentials", content = @Content),
                @ApiResponse(responseCode = "403", description = "Board membership required", content = @Content),
                @ApiResponse(responseCode = "404", description = "Board not found", content = @Content)
            })
    SseEmitter subscribe(@PathVariable("boardId") UUID boardId,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access caller) throws IOException {
        boolean member = events.findBoardMembership(boardId, caller.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        if (!member) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Board membership required");
        }

        return updates.subscribe(boardId, () -> sessions.active(caller)
                && events.findBoardMembership(boardId, caller.getName()).orElse(false));
    }
}
