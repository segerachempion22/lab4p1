package exception;

import lombok.experimental.StandardException;

@StandardException
public class PromoCodeExpiredException extends Exception {
  private static final long serialVersionUID = 1L;
}
