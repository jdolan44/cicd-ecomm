package com.fantastic.user.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

@RestControllerAdvice
public class UserExceptionHandler
{
    @ExceptionHandler(UserAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleUserAlreadyExists(UserAlreadyExistsException exception,
                                                                 HttpServletRequest request)
    {
        return createProblemDetail(HttpStatus.CONFLICT,
                                   "User already exists",
                                   exception,
                                   request);
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleUserNotFound(UserNotFoundException exception,
                                                            HttpServletRequest request)
    {
        return createProblemDetail(HttpStatus.NOT_FOUND,
                                   "User not found",
                                   exception,
                                   request);
    }

    @ExceptionHandler(UserValidationException.class)
    public ResponseEntity<ProblemDetail> handleUserValidation(UserValidationException exception,
                                                              HttpServletRequest request)
    {
        return createProblemDetail(HttpStatus.BAD_REQUEST,
                                   "Invalid user",
                                   exception,
                                   request);
    }

    private ResponseEntity<ProblemDetail> createProblemDetail(HttpStatus status,
                                                              String title,
                                                              RuntimeException exception,
                                                              HttpServletRequest request)
    {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status,
                                                                       exception.getMessage());
        problemDetail.setTitle(title);
        problemDetail.setInstance(URI.create(request.getRequestURI()));

        return ResponseEntity.status(status).body(problemDetail);
    }
}
