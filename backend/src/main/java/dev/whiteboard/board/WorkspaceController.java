package dev.whiteboard.board;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class WorkspaceController {

    @GetMapping({"/", "/login", "/register", "/workspace/{boardId}"})
    String openWorkspace() {
        // Keep the board URL while serving the Vite entry point.
        return "forward:/index.html";
    }
}
