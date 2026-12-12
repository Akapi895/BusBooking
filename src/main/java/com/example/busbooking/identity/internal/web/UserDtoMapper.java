package com.example.busbooking.identity.internal.web;

import com.example.busbooking.identity.internal.application.AuthenticatedUser;
import com.example.busbooking.identity.internal.application.UpdateProfileCommand;
import org.springframework.stereotype.Component;

@Component
public class UserDtoMapper {
    public UpdateProfileCommand command(UpdateProfileRequest request) {
        return new UpdateProfileCommand(request.fullName(), request.phone());
    }
    public UserResponse user(AuthenticatedUser user) {
        return new UserResponse(user.id(), user.fullName(), user.email(), user.phone(), user.role(), user.emailVerified());
    }
}
