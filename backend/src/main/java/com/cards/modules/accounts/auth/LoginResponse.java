package com.cards.modules.accounts.auth;

public record LoginResponse(String accessToken, String tokenType, String refreshToken) {}
