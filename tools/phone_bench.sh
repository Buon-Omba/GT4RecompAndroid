#!/usr/bin/env bash
# phone_bench.sh <nome> [KEY=VALUE ...]: riavvia GT4 sul telefono dal salvataggio rapido più recente con quelle variabili
# (env.txt), aspetta 15 s e fa la media di fps e rallentamento su 20 s
ADB=~/Android/Sdk/platform-tools/adb
G=/storage/emulated/0/Android/data/com.gt4recomp.android/files/gt4
name=$1; shift
$ADB shell "printf '%s\n' --load-state newest > $G/args.txt; : > $G/env.txt"
for kv in "$@"; do $ADB shell "echo '$kv' >> $G/env.txt"; done
$ADB shell am force-stop com.gt4recomp.android
$ADB logcat -c
$ADB shell am start -n com.gt4recomp.android/.SetupActivity > /dev/null
sleep 35
$ADB logcat -d -s GT4 > /tmp/claude-1000/-home-utente-ClaudeCodeDir-decomp/f7d3a50b-d4b1-4560-b2ac-0d6df7b89a22/scratchpad/bench_$name.log
python3 - "$name" /tmp/claude-1000/-home-utente-ClaudeCodeDir-decomp/f7d3a50b-d4b1-4560-b2ac-0d6df7b89a22/scratchpad/bench_$name.log <<'PY'
import re,sys
name,f=sys.argv[1],sys.argv[2]
L=open(f,errors='replace').read()
sp=re.findall(r'\[speed\].*?([\d.]+) fps\s+CPU (\d+)%\s+GPU (\d+)%.*?(?:stretched x([\d.]+))?$',L,re.M)[-20:]
if not sp: print(name,'nessuna misura'); print('\n'.join(l for l in L.splitlines() if 'crash' in l or 'panick' in l or 'state' in l)[:800]); sys.exit()
fps=sum(float(a) for a,*_ in sp)/len(sp); st=sum(float(d or 1) for *_,d in sp)/len(sp)
print(f"{name:20s} {fps:5.1f} fps  rallentamento x{st:.2f}  velocità del gioco ~{100/st:.0f}%  ({len(sp)} s)")
PY
