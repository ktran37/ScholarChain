W=$1; trap 'print -r -- "NONZERO rc=$? at $1" >&2' ERR
cd $W/clone
for n in 1 2 3; do
  print "=== block $n"; source $W/blocks/demo-block-$n.sh; print "=== block $n last rc $?"
done
pwd; git rev-parse HEAD; git status --short | wc -l; ls -l $HOME/sc-demo | awk '{print $1,$5,$NF}'
