package exception;

import lombok.experimental.StandardException;

@StandardException
public class InvalidSubscriptionException extends RuntimeException {
  private static final long serialVersionUID = 1L;
}
