package com.gesmio.platform.common.exception;

/**
 * Thrown when an authenticated user has no employee profile linked to their account.
 * Rendered as HTTP 422 with a stable machine-readable {@code code} property.
 */
public class EmployeeProfileNotLinkedException extends BusinessException {

    public static final String CODE = "EMPLOYEE_PROFILE_NOT_LINKED";

    public EmployeeProfileNotLinkedException() {
        super("No employee profile is linked to your user account");
    }
}
