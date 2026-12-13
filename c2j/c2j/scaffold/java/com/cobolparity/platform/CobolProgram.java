package com.cobolparity.platform;

import com.cobolparity.runtime.CobRecord;

/**
 * A translated COBOL program. Batch programs implement {@link #run}; called subprograms (PROCEDURE
 * DIVISION USING) implement {@link #call}; CICS online programs implement {@link #handle}.
 */
public interface CobolProgram {
  /** Batch entry (JCL EXEC PGM=). {@code args[0]} is the PARM string if any. Returns RETURN-CODE. */
  default int run(String[] args) {
    throw new UnsupportedOperationException(getClass().getSimpleName() + " has no batch entry");
  }

  /**
   * CALL 'PROG' USING a b c: each argument is the caller's storage, passed BY REFERENCE (the callee
   * writes into the same bytes). Returns RETURN-CODE.
   */
  default int call(CobRecord... using) {
    throw new UnsupportedOperationException(getClass().getSimpleName() + " has no CALL entry");
  }

  /** CICS online entry: one pseudo-conversational task. */
  default void handle(CicsContext cics) {
    throw new UnsupportedOperationException(getClass().getSimpleName() + " has no CICS entry");
  }
}
