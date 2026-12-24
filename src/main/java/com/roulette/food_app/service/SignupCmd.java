package com.roulette.food_app.service;

public record SignupCmd(String name, String email, String password) {

    /** Masks the password: toString() output tends to end up in logs. */
    @Override
    public String toString() {
        return "SignupCmd[name=" + name + ", email=" + email + ", password=***]";
    }
}
