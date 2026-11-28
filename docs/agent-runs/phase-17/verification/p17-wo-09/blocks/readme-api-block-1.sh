sbt services/assembly
umask 077
mkdir -p "$HOME/sc-demo"
openssl rand -hex 36 -out "$HOME/sc-demo/token"
printf 'Authorization: Bearer %s\n' "$(cat "$HOME/sc-demo/token")" > "$HOME/sc-demo/auth.header"
SCHOLARCHAIN_SERVICES_MODE=local SCHOLARCHAIN_API_TOKEN_FILE="$HOME/sc-demo/token" SCHOLARCHAIN_SERVICES_HOST=127.0.0.1 SCHOLARCHAIN_SERVICES_PORT=8080 java -Xmx768m -jar modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar
