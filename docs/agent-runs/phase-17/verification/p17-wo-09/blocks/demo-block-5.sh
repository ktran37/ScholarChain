cd "$HOME/sc-demo/clone"
JAR="$HOME/sc-demo/clone/modules/services/target/scala-3.3.9/scholarchain-services-assembly-0.1.0-SNAPSHOT.jar"
BASE=http://127.0.0.1:8080
AUTH="$HOME/sc-demo/auth.header"
curl -s "$BASE/readyz"
