package dev.whiteboard.board;

import java.io.IOException;
import java.security.Principal;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
class BoardUpdatesController {

    private final BoardEventStore events;
    private final BoardStrokeUpdates updates;

    BoardUpdatesController(BoardEventStore events, BoardStrokeUpdates updates) {
        this.events = events;
        this.updates = updates;
    }

    @GetMapping(path = "/boards/{boardId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter subscribe(@PathVariable("boardId") UUID boardId, Principal caller) throws IOException {
        boolean member = events.findBoardMembership(boardId, caller.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Board not found"));
        if (!member) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Board membership required");
        }

        return updates.subscribe(boardId);
    }
}
