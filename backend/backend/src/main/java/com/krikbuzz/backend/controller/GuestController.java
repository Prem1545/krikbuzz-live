
package com.krikbuzz.backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.krikbuzz.backend.dto.GuestRequest;
import com.krikbuzz.backend.dto.GuestResponse;
import com.krikbuzz.backend.service.GuestService;

@RestController
@RequestMapping("/api/guests")
public class GuestController {

    private final GuestService guestService;

    public GuestController(GuestService guestService) {
        this.guestService = guestService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public GuestResponse registerGuest(
            @RequestBody GuestRequest request) {

        return guestService.createGuest(request);
    }
}
