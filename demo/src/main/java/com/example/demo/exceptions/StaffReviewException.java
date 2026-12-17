package com.example.demo.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/** SCRUM-290: error ของ Staff review moderation — format { status, error, message } ตาม SCRUM-287 */
@Getter
public class StaffReviewException extends RuntimeException {

    public static final String REASON_REQUIRED = "REASON_REQUIRED";
    public static final String INVALID_STATUS_FILTER = "INVALID_STATUS_FILTER";
    public static final String INVALID_PAGINATION = "INVALID_PAGINATION";
    public static final String FORBIDDEN = "FORBIDDEN";
    public static final String REVIEW_NOT_FOUND = "REVIEW_NOT_FOUND";
    public static final String INVALID_REVIEW_STATE = "INVALID_REVIEW_STATE";

    private final HttpStatus status;
    private final String error;

    public StaffReviewException(HttpStatus status, String error, String message) {
        super(message);
        this.status = status;
        this.error = error;
    }
}
