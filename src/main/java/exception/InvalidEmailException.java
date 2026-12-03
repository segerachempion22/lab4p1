package exception;

import lombok.experimental.StandardException;

@StandardException
public class InvalidEmailException extends RuntimeException {
  private static final long serialVersionUID = 1L;
}
