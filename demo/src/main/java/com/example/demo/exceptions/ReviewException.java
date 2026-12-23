package com.example.demo.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/** Review and review-report errors with codes that the frontend can map to user messages. */
@Getter
public class ReviewException extends RuntimeException {

    public static final String NOT_ENROLLED = "NOT_ENROLLED";
    public static final String ALREADY_REVIEWED = "ALREADY_REVIEWED";
    public static final String INVALID_REVIEW = "INVALID_REVIEW";
    public static final String REVIEW_NOT_FOUND = "REVIEW_NOT_FOUND";
    public static final String ALREADY_REPORTED = "ALREADY_REPORTED";
    public static final String REVIEW_NOT_REPORTABLE = "REVIEW_NOT_REPORTABLE";
    public static final String INVALID_REPORT = "INVALID_REPORT";
    public static final String FORBIDDEN = "FORBIDDEN";

    private final HttpStatus status;
    private final String code;

    public ReviewException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
}
