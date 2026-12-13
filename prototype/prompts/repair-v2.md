{{prompt}}

---

## Repair round {{round}}: your previous answer was not accepted

This is your previous answer to the task above:

{{source}}

The verifier found:

{{feedback}}

Find the cause of each problem in the COBOL semantics and fix it generically. The datasets are a
sample and any values above come from them: never special-case particular values, accounts,
records or datasets, and never hard-code output. Keep everything that already works unchanged,
keep the `// RULE` and `// ASSUMPTION:` comments, and output the corrected complete Java file in
exactly one fenced code block (```java ... ```), with no text before or after it.
