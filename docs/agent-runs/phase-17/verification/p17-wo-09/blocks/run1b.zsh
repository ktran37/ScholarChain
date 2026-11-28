W=$1; trap 'print -r -- "NONZERO rc=$? " >&2' ERR
export CURL_HOME=$W/raw/curlcfg
D=$W/raw/demo
run() { }
for x in block-5 item-01-1 item-01-2 item-03-1 item-05-1 item-07-1 item-07-2 item-08-1 item-08-2 item-09-1 item-10-1 item-14-1 block-6 block-7 block-8 block-9 block-10 item-11-1 item-11-2 item-12-1 item-13-1 item-18-1 item-20-1 item-21-1; do
  source $W/blocks/demo-$x.sh > $D/$x.stdout 2> $D/$x.stderr
  print "$x rc=$? stdout_bytes=$(wc -c < $D/$x.stdout | tr -d ' ') stderr=$(head -c 300 $D/$x.stderr | tr '\n' '|')"
done
