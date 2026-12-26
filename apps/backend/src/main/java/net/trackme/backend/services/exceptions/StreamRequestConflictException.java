package net.trackme.backend.services.exceptions;

public class StreamRequestConflictException extends RuntimeException {
  public StreamRequestConflictException(String message) {
    super(message);
  }
}
