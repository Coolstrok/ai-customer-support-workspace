package com.aisupport.workspace.auth;

import com.aisupport.workspace.user.UserResponse;

/** @param expiresIn seconds until {@code accessToken} expires */
public record LoginResponse(String accessToken, String tokenType, long expiresIn, UserResponse user) {
}
