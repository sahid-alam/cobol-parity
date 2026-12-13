{{prompt}}

---

## Repair round {{round}}: your previous translation is NOT equivalent

This is the translation you produced for the task above:

```java
{{source}}
```

The verifier ran it against the COBOL program and found:

{{feedback}}

Find the cause of each difference in the COBOL semantics and fix it generically. The datasets are
a sample and the values above come from them: never special-case particular values, accounts,
records or datasets, and never hard-code expected output. Keep everything that already works
unchanged, keep the `// RULE` and `// ASSUMPTION:` comments, and output the corrected complete
Java file in exactly one fenced code block (```java ... ```), with no text before or after it.
