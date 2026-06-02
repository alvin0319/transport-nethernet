package dev.minjae.bedrock.nethernet.identity;

public class IdentityValidationException extends Exception {

    public IdentityValidationException(String message) {
        super(message);
    }

    public IdentityValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
