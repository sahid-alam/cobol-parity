identification division.
program-id. FREE.
data division.
working-storage section.
01 WS-A pic 9(3) value 1.
01 WS-B pic 9(3)v99.
procedure division.
MAIN-PARA.
    compute WS-B = WS-A / 7
    display WS-B.
OTHER-PARA.
    display 'x'.
    stop run.
