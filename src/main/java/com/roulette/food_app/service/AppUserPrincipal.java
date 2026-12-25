package com.roulette.food_app.service;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import com.roulette.food_app.entity.UserEntity;

/**
 * UserDetails that carries the user's id/name/email so controllers don't need a follow-up DB lookup.
 *
 * <p>Stored in Redis as part of the session. Increase {@code serialVersionUID} only for an
 * incompatible change to the fields: it logs out everyone who logged in before it.
 */
public class AppUserPrincipal implements UserDetails, CredentialsContainer {

    private static final long serialVersionUID = 1L;

    private final Long id;
    private final String name;
    private final String email;
    private String passwordHash;

    public AppUserPrincipal(UserEntity user) {
        this.id = user.getId();
        this.name = user.getName();
        this.email = user.getEmail();
        this.passwordHash = user.getPasswordHash();
    }

    public UserResult toUserResult() {
        return new UserResult(id, name, email);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    /** Called by ProviderManager after login, so the hash is not kept in the HTTP session. */
    @Override
    public void eraseCredentials() {
        passwordHash = null;
    }

    @Override
    public String getUsername() {
        return email;
    }
}
