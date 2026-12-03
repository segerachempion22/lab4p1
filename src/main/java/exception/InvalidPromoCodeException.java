package exception;

import lombok.experimental.StandardException;

@StandardException
public class InvalidPromoCodeException extends RuntimeException {
  private static final long serialVersionUID = 1L;
}
