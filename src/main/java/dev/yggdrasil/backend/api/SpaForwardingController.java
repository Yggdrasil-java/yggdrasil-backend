package dev.yggdrasil.backend.api;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Forwards non-API, extensionless browser routes to {@code /index.html} so an embedded
 * Angular Single-Page Application works cleanly with HTML5 client-side routing
 * (compatible with Spring Framework 7's {@code PathPatternParser}).
 */
@Controller
public class SpaForwardingController {

    @RequestMapping({
        "/models/{revisionId}",
        "/{segment1:^(?!api$|actuator$|swagger-ui$|v3$)[^\\.]+}",
        "/{segment1:^(?!api$|actuator$|swagger-ui$|v3$)[^\\.]+}/{segment2:[^\\.]+}",
        "/{segment1:^(?!api$|actuator$|swagger-ui$|v3$)[^\\.]+}/{segment2:[^\\.]+}/{segment3:[^\\.]+}",
        "/{segment1:^(?!api$|actuator$|swagger-ui$|v3$)[^\\.]+}/{segment2:[^\\.]+}/{segment3:[^\\.]+}/{segment4:[^\\.]+}"
    })
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
