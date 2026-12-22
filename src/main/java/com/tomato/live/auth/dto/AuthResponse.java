
package com.tomato.live.auth.dto;

import java.util.Set;

public record AuthResponse(

    String accessToken,

    String tokenType,

    Long userId,

    String name,

    String email,

    Set<String> roles

) {
}
