package dev.whiteboard;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@OpenAPIDefinition(info = @Info(title = "Time-Travel Whiteboard API", version = "0.1",
        description = "Read and replay boards, save strokes, create forks, and subscribe to live updates."),
        security = @SecurityRequirement(name = "accessCookie"))
@SecurityScheme(name = "accessCookie", type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.COOKIE, paramName = "WB_ACCESS")
public class WhiteboardApplication {

    public static void main(String[] args) {
        SpringApplication.run(WhiteboardApplication.class, args);
    }
}
