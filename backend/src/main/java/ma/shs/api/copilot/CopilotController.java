package ma.shs.api.copilot;

import java.util.List;
import ma.shs.api.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Routes de consentement et de consultation du quota Copilot. */
@RestController
public class CopilotController {

    private final CopilotConsentService consentService;
    private final CopilotQuotaService quotaService;

    public CopilotController(CopilotConsentService consentService, CopilotQuotaService quotaService) {
        this.consentService = consentService;
        this.quotaService = quotaService;
    }

    @GetMapping("/copilot/consents")
    public List<CopilotConsentDto> consents(Authentication authentication) {
        return consentService.active(CurrentUser.id(authentication));
    }

    @PutMapping("/copilot/consents/{scope}")
    public CopilotConsentDto grant(Authentication authentication, @PathVariable("scope") CopilotScope scope) {
        return consentService.grant(CurrentUser.id(authentication), scope);
    }

    @DeleteMapping("/copilot/consents/{scope}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(Authentication authentication, @PathVariable("scope") CopilotScope scope) {
        consentService.revoke(CurrentUser.id(authentication), scope);
    }

    @GetMapping("/copilot/quota")
    public CopilotQuotaDto quota(Authentication authentication) {
        return quotaService.current(CurrentUser.id(authentication));
    }
}