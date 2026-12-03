package exception;

import lombok.experimental.StandardException;

@StandardException
public class DuplicateSubscriptionException extends Exception {
  private static final long serialVersionUID = 1L;
}
