(umask 077 && openssl rand -hex 36 -out "$HOME/sc-demo/token")
(umask 077 && printf 'Authorization: Bearer %s\n' "$(cat "$HOME/sc-demo/token")" > "$HOME/sc-demo/auth.header")
