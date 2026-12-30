package it.eng.dcp.issuer.rest;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Routes the bundled Angular SPA under {@code /ui/} when {@code dcp.security.ui.enabled=true}.
 */
@Controller
@ConditionalOnProperty(name = "dcp.security.ui.enabled", havingValue = "true")
public class IssuerUiController {

    /**
     * Redirects the root and bare {@code /ui} paths to the SPA entry point {@code /ui/}.
     *
     * @return redirect view name targeting {@code /ui/}
     */
    @GetMapping({"/", "/ui"})
    public String redirectToUi() {
        return "redirect:/ui/";
    }

    /**
     * Forwards the {@code /ui/} entry point and client-side SPA routes without file extensions to {@code /ui/index.html}.
     *
     * @return forward view name targeting {@code /ui/index.html}
     */
    @GetMapping({
            "/ui/",
            "/ui/{segment:[^\\.]+}",
            "/ui/{s1:[^\\.]+}/{s2:[^\\.]+}",
            "/ui/{s1:[^\\.]+}/{s2:[^\\.]+}/{s3:[^\\.]+}"
    })
    public String forwardSpa() {
        return "forward:/ui/index.html";
    }
}
