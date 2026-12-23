package com.project.movie_recommendation.exception;

import com.project.movie_recommendation.dto.request.AuthenticationRequest;
import com.project.movie_recommendation.entity.User;
import com.project.movie_recommendation.repository.UserRepository;
import com.project.movie_recommendation.service.AuthenticationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ErrorResponseTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void refusedAndMissingResourcesKeepTheirStatus() {
        assertEquals(HttpStatus.FORBIDDEN, status(ErrorCode.UNAUTHORIZED_ACCESS));
        assertEquals(HttpStatus.NOT_FOUND, status(ErrorCode.WATCHLIST_NOT_FOUND));
        assertEquals(HttpStatus.BAD_REQUEST, status(ErrorCode.RATING_INVALID));
    }

    @Test
    void unknownEmailAndWrongPasswordLookTheSame() {
        UserRepository users = mock(UserRepository.class);
        User user = User.builder().email("a@example.test")
                .passwordHash(new BCryptPasswordEncoder(10).encode("right-password")).build();
        when(users.findByEmail("a@example.test")).thenReturn(Optional.of(user));
        AuthenticationService service = new AuthenticationService(users);

        for (String email : new String[]{"a@example.test", "nobody@example.test"}) {
            AuthenticationRequest request = new AuthenticationRequest();
            request.setEmail(email);
            request.setPassword("wrong-password");
            AppException error = assertThrows(AppException.class, () -> service.authenticate(request));
            assertEquals(ErrorCode.INVALID_CREDENTIALS, error.getErrorCode());
        }
    }

    private HttpStatus status(ErrorCode code) {
        return (HttpStatus) handler.handlingAppException(new AppException(code)).getStatusCode();
    }
}
