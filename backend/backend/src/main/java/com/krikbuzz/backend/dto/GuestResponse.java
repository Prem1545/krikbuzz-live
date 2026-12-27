
package com.krikbuzz.backend.dto;

public class GuestResponse {

    private Long id;
    private String username;
    private String guestToken;

    public GuestResponse(Long id, String username, String guestToken) {
        this.id = id;
        this.username = username;
        this.guestToken = guestToken;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getGuestToken() {
        return guestToken;
    }
}
