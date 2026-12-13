       identification division.
       program-id. lower.
       data division.
       working-storage section.
       01  ws-rec.
           05  ws-amt    pic s9(5)v99.
           05  ws-tot    pic s9(7)v99.
       01  ws-flag       pic x value 'a'.
       procedure division.
       main-para.
           perform until ws-flag = 'x'
              if ws-flag = 'a'
                 move 'x' to ws-flag
              else
                 display 'else'
              end-if
           end-perform
           compute ws-tot rounded = ws-amt * 3
           stop run.
