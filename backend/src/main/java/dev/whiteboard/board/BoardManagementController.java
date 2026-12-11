package dev.whiteboard.board;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import dev.whiteboard.security.AccountSessions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/boards")
class BoardManagementController {

    private final BoardDirectory directory;
    private final BoardInvitations invitations;

    BoardManagementController(BoardDirectory directory, BoardInvitations invitations) {
        this.directory = directory;
        this.invitations = invitations;
    }

    @GetMapping
    @Operation(summary = "List boards the account belongs to", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "401")})
    List<BoardDirectory.Summary> boards(@Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        return directory.list(user.accountId());
    }

    @PostMapping
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @Operation(summary = "Create an empty board owned by the current account",
            description = "Requires the CSRF cookie and X-CSRF-TOKEN header.", responses = {
                    @ApiResponse(responseCode = "201"), @ApiResponse(responseCode = "400"),
                    @ApiResponse(responseCode = "401"), @ApiResponse(responseCode = "403")})
    ResponseEntity<BoardDirectory.Summary> create(
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user, @RequestBody NewBoard request) {
        var board = directory.create(user.accountId(), request.name());
        return ResponseEntity.created(URI.create("/boards/" + board.boardId())).body(board);
    }

    @GetMapping("/{boardId}/members")
    @Operation(summary = "List a board's members as its owner", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "401"),
            @ApiResponse(responseCode = "403"), @ApiResponse(responseCode = "404")})
    List<BoardDirectory.Member> members(@PathVariable UUID boardId,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        return directory.members(boardId, user.accountId());
    }

    @PatchMapping("/{boardId}/members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @Operation(summary = "Change a member between editor and viewer as the owner",
            description = "Requires CSRF. The owner role cannot be edited.", responses = {
                    @ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "400"),
                    @ApiResponse(responseCode = "401"), @ApiResponse(responseCode = "403"),
                    @ApiResponse(responseCode = "404"), @ApiResponse(responseCode = "409")})
    void edit(@PathVariable UUID boardId, @PathVariable UUID memberId, @RequestBody MemberRole request,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        directory.editMember(boardId, user.accountId(), memberId, request.role());
    }

    @DeleteMapping("/{boardId}/members/{memberId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @Operation(summary = "Remove a member as the board owner", description = "Requires CSRF.", responses = {
            @ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "401"),
            @ApiResponse(responseCode = "403"), @ApiResponse(responseCode = "404"), @ApiResponse(responseCode = "409")})
    void remove(@PathVariable UUID boardId, @PathVariable UUID memberId,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        directory.removeMember(boardId, user.accountId(), memberId);
    }

    @GetMapping("/{boardId}/invitations")
    @Operation(summary = "List pending invitations as the board owner", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "401"),
            @ApiResponse(responseCode = "403"), @ApiResponse(responseCode = "404")})
    List<BoardInvitations.Outgoing> outgoing(@PathVariable UUID boardId,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        return invitations.outgoing(boardId, user.accountId());
    }

    @PostMapping("/{boardId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @Operation(summary = "Invite an account or issue a single-use share link as the owner",
            description = "Requires CSRF. A share code is returned only at creation.", responses = {
                    @ApiResponse(responseCode = "201"), @ApiResponse(responseCode = "400"),
                    @ApiResponse(responseCode = "401"), @ApiResponse(responseCode = "403"),
                    @ApiResponse(responseCode = "404")})
    BoardInvitations.Created invite(@PathVariable UUID boardId, @RequestBody NewInvite request,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        return invitations.create(boardId, user.accountId(), request.kind(), request.username(), request.role());
    }

    @DeleteMapping("/{boardId}/invitations/{inviteId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @Operation(summary = "Revoke a pending invitation as the board owner", description = "Requires CSRF.", responses = {
            @ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "401"),
            @ApiResponse(responseCode = "403"), @ApiResponse(responseCode = "404")})
    void revoke(@PathVariable UUID boardId, @PathVariable UUID inviteId,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        invitations.revoke(boardId, user.accountId(), inviteId);
    }

    @GetMapping("/invitations")
    @Operation(summary = "List active invitations addressed to the current account", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "401")})
    List<BoardInvitations.Incoming> incoming(@Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        return invitations.incoming(user.accountId());
    }

    @PostMapping("/invitations/{inviteId}/accept")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @Operation(summary = "Accept an invitation addressed to the current account", description = "Requires CSRF.",
            responses = {@ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "401"),
                    @ApiResponse(responseCode = "403"), @ApiResponse(responseCode = "404")})
    Joined accept(@PathVariable UUID inviteId,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        return new Joined(invitations.accept(inviteId, user.accountId()));
    }

    @PostMapping("/invitations/redeem")
    @Parameter(name = "X-CSRF-TOKEN", in = ParameterIn.HEADER, required = true)
    @Operation(summary = "Redeem a single-use board share code", description = "Requires CSRF.", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "401"),
            @ApiResponse(responseCode = "403"), @ApiResponse(responseCode = "404")})
    Joined redeem(@RequestBody ShareCode request,
            @Parameter(hidden = true) @AuthenticationPrincipal AccountSessions.Access user) {
        return new Joined(invitations.redeem(request.code(), user.accountId()));
    }

    record NewBoard(String name) {
    }

    record MemberRole(@Schema(allowableValues = {"EDITOR", "VIEWER"}) String role) {
    }

    record NewInvite(@Schema(allowableValues = {"USERNAME", "LINK"}) String kind, String username,
            @Schema(allowableValues = {"EDITOR", "VIEWER"}) String role) {
    }

    record ShareCode(String code) {
        @Override
        public String toString() {
            return "ShareCode[redacted]";
        }
    }

    record Joined(UUID boardId) {
    }
}
