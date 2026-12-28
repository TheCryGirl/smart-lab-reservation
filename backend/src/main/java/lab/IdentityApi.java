package lab;

import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class IdentityApi {
    private final Auth auth;
    private final IdentityService identities;

    public IdentityApi(Auth auth, IdentityService identities) {
        this.auth = auth;
        this.identities = identities;
    }

    @PostMapping("/auth/register")
    public Auth.User register(@RequestBody IdentityService.Registration data) {
        return auth.login(identities.register(data));
    }

    @PostMapping("/auth/login")
    public Auth.User login(@RequestBody IdentityService.Credentials data) {
        return auth.login(identities.verify(data));
    }

    @GetMapping("/auth/me")
    public Auth.User me() {
        return auth.current();
    }

    @PostMapping("/auth/logout")
    public Map<String, Boolean> logout() {
        auth.logout();
        return Map.of("ok", true);
    }

    @GetMapping("/admin/users")
    public List<Auth.User> users() {
        auth.admin();
        return identities.users();
    }

    @PostMapping("/admin/users/{id}")
    public Auth.User update(@PathVariable long id, @RequestBody IdentityService.Change data) {
        return identities.update(auth.admin().id(), id, data);
    }
}
