s{/private/tmp/claude-501/[^/\s"]+/[^/\s"]+/scratchpad/wo09}{<WO09>}g; s{/private/tmp/claude-501/[^/\s"]+/[^/\s"]+}{<SCRATCH>}g;
s{/Users/[A-Za-z0-9_.]+}{<HOME>}g; s{-Users-[A-Za-z0-9_.]+-}{-<HOME>-}g; s{\bUSERNAME}{<USER>}g; s{HOSTNAME(\.local)?}{<HOST>}g; s{\bLANIP\b}{<LAN-IP>}g; s{/var/folders/[a-z0-9_]+/[a-z0-9_]+}{<TMPDIR>}g;
