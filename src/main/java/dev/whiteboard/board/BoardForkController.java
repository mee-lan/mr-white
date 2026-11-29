package dev.whiteboard.board;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;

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
    ResponseEntity<ForkCreated> fork(@PathVariable("boardId") UUID parentId, @RequestBody JsonNode request,
            Principal caller, CsrfToken csrfToken) {
        JsonNode cutoff = request.path("atSequence");
        if (!cutoff.isIntegralNumber() || !cutoff.canConvertToLong() || cutoff.longValue() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "atSequence must be a nonnegative integer");
        }

        try {
            UUID forkId = forks.fork(parentId, cutoff.longValue(), caller.getName())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Editor role required"));
            return ResponseEntity.created(URI.create("/boards/" + forkId))
                    .header(csrfToken.getHeaderName(), csrfToken.getToken())
                    .body(new ForkCreated(forkId));
        } catch (EmptyResultDataAccessException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Board or version not found", exception);
        }
    }

    private record ForkCreated(UUID boardId) {
    }
}
