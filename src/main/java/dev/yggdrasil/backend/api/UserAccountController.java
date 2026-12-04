package dev.yggdrasil.backend.api;

import dev.yggdrasil.backend.api.dto.CreateUserAccountRequest;
import dev.yggdrasil.backend.api.dto.ResetPasswordRequest;
import dev.yggdrasil.backend.api.dto.UpdateUserAccountRequest;
import dev.yggdrasil.backend.api.dto.UserAccountResponse;
import dev.yggdrasil.backend.application.UserAccountService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Administrative CRUD endpoints for managing platform user accounts, RBAC roles, and password resets.
 */
@RestController
@RequestMapping("/api/v1/accounts")
public class UserAccountController {

    private final UserAccountService userAccountService;

    public UserAccountController(UserAccountService userAccountService) {
        this.userAccountService = userAccountService;
    }

    @GetMapping
    public List<UserAccountResponse> listAccounts() {
        return userAccountService.listAll();
    }

    @GetMapping("/{accountId}")
    public UserAccountResponse getAccount(@PathVariable("accountId") String accountId) {
        return userAccountService.getById(accountId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserAccountResponse createAccount(@RequestBody CreateUserAccountRequest request) {
        return userAccountService.createAccount(request);
    }

    @PutMapping("/{accountId}")
    public UserAccountResponse updateAccount(
        @PathVariable("accountId") String accountId,
        @RequestBody UpdateUserAccountRequest request
    ) {
        return userAccountService.updateAccount(accountId, request);
    }

    @PutMapping("/{accountId}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(
        @PathVariable("accountId") String accountId,
        @RequestBody ResetPasswordRequest request
    ) {
        userAccountService.resetPassword(accountId, request);
    }

    @DeleteMapping("/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(@PathVariable("accountId") String accountId) {
        userAccountService.deleteAccount(accountId);
    }
}
