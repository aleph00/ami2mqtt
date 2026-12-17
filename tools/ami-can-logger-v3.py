#!/usr/bin/env python3
"""Passive Citroen Ami CAN logger; current and power positive on discharge."""
import argparse
import csv
import datetime as dt
import re
import time
from pathlib import Path
import serial

EXTRA = {
    "593": ("cell_candidate_V", "cell_593_raw", "cell_593_hex"),
    "594": ("battery_temp1_raw", "battery_temp2_raw", "temp_594_hex"),
    "582": ("charge_remaining_s_candidate", "charge_582_hex"),
    "591": ("charger_pct_candidate", "charger_591_hex"),
}

def extra_decode(cid, d):
    raw = int.from_bytes(d[:2], "little")
    hx = d.hex(" ")
    if cid == "593": return (raw / 100, raw, hx)
    if cid == "594": return (raw, int.from_bytes(d[3:5], "little"), hx)
    if cid == "582": return ("" if raw == 65535 else raw, hx)
    if cid == "591": return (raw if raw <= 100 else "", hx)
    raise ValueError(cid)



def decode(data):
    if len(data) != 8:
        raise ValueError('Expected eight bytes')
    i = -int.from_bytes(data[:2], 'little', signed=True) / 10
    u = int.from_bytes(data[2:4], 'little') / 100
    return u, i, u*i, data[5]


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--port', default='/dev/rfcomm0')
    p.add_argument('--baud', type=int, default=38400)
    p.add_argument('--filter', choices=['580','58X','59X','5XX'], default='5XX')
    p.add_argument('--output', default=dt.datetime.now().strftime('ami-can-%Y%m%d-%H%M%S'))
    a = p.parse_args()
    base = Path(a.output)
    start = time.monotonic()
    prev = None
    discharge = regen = ah_out = ah_in = 0.0
    extra = {}
    count = gaps = 0
    odo = speed = odo_t = odo_start = None
    with serial.Serial(a.port, a.baud, timeout=.2, xonxoff=False, rtscts=False, dsrdtr=False) as s, open(str(base)+'.log','x', buffering=1) as log, open(str(base)+'.csv','x',newline='',buffering=1) as out:
        def command(cmd):
            s.write((cmd+'\r').encode())
            deadline = time.monotonic()+5
            buf = bytearray()
            while time.monotonic()<deadline:
                b=s.read(1)
                if b==b'>':
                    result=buf.decode('ascii','replace').strip()
                    log.write(f'# {cmd}: {result!r}\n')
                    return result
                buf.extend(b)
            raise RuntimeError(f'No ELM prompt: {cmd}')
        def stamp():
            return dt.datetime.now().astimezone().isoformat(timespec='milliseconds')
        w=csv.writer(out)
        w.writerow(['timestamp','elapsed_s','voltage_V','discharge_current_A','discharge_power_W','soc_pct','discharged_Wh','recovered_Wh','net_Wh','gap','odometer_km','speed_kmh','distance_km','odo_age_s','discharged_Ah','recovered_Ah','net_Ah','cell_mean_V','cell_mean_minus_candidate_mV'] + [col for cid, cols in EXTRA.items() for col in (*cols, f'age_{cid}_s')])
        try:
            command('ATZ')
            for cmd in ['ATE0','ATL0','ATS1','ATH1','ATSP6','ATCAF0','ATCFC0','ATCSM1','ATCRA'+a.filter]:
                result=command(cmd)
                if 'OK' not in result.split():
                    raise RuntimeError(f'{cmd} refused: {result}; capture cancelled')
            print(f'Capture {a.filter} -> {base}.csv / .log; Ctrl+C to stop',flush=True)
            start=time.monotonic()
            s.write(b'ATMA\r')
            buf=bytearray()
            last_print=0
            while True:
                b=s.read(1)
                if not b: continue
                if b==b'>':
                    log.write(f'{stamp()} # monitor stopped: {buf!r}\n')
                    raise RuntimeError('ELM monitor stopped; inspect log')
                if b not in (b'\r',b'\n'):
                    buf.extend(b)
                    if len(buf)>4096: raise RuntimeError('Malformed serial stream')
                    continue
                if not buf: continue
                t=time.monotonic()-start
                wall=stamp()
                line=buf.decode('ascii','replace').strip(); buf.clear()
                log.write(f'{wall} {t:.6f} {line}\n')
                if not re.fullmatch(r'[0-9A-Fa-f]{3}(?:\s+[0-9A-Fa-f]{2}){8}',line):
                    if 'BUFFER FULL' in line.upper() or 'CAN ERROR' in line.upper():
                        raise RuntimeError(line)
                    continue
                fields=line.split()
                cid=fields[0].upper()
                if cid in EXTRA:
                    extra[cid]=(t,extra_decode(cid,bytes.fromhex(' '.join(fields[1:]))))
                    continue
                if cid=='581':
                    data=bytes.fromhex(' '.join(fields[1:]))
                    odo=int.from_bytes(data[4:7], 'little')/10
                    speed=data[7]
                    odo_t=t
                    if odo_start is None: odo_start=odo
                    continue
                if fields[0].upper()!='580': continue
                u,i,power,soc=decode(bytes.fromhex(' '.join(fields[1:])))
                gap=0
                if prev is not None:
                    delta=t-prev[0]
                    if 0<delta<=.5:
                        # Integrate positive and negative power separately, including zero crossings.
                        old=prev[1]
                        oi=prev[2]
                        if oi*i<0:
                            f_i=abs(oi)/(abs(oi)+abs(i))
                            a1=oi*delta*f_i/7200; a2=i*delta*(1-f_i)/7200
                            ah_out+=max(a1,0)+max(a2,0); ah_in+=max(-a1,0)+max(-a2,0)
                        else:
                            ai=(oi+i)*delta/7200
                            ah_out+=max(ai,0); ah_in+=max(-ai,0)
                        if old*power<0:
                            f=abs(old)/(abs(old)+abs(power))
                            e1=old*delta*f/7200; e2=power*delta*(1-f)/7200
                            discharge+=max(e1,0)+max(e2,0); regen+=max(-e1,0)+max(-e2,0)
                        else:
                            e=(old+power)*delta/7200
                            discharge+=max(e,0); regen+=max(-e,0)
                    else: gap=1; gaps+=1
                prev=(t,power,i); count+=1
                fresh = odo_t is not None and t-odo_t <= 2.5
                extras=[]
                for cid, cols in EXTRA.items():
                    rec=extra.get(cid)
                    age=t-rec[0] if rec else None
                    extras.extend(list(rec[1]) if rec and age<=2.5 else ['']*len(cols))
                    extras.append(f'{age:.3f}' if age is not None else '')
                cell=extra.get('593')
                cv=cell[1][0] if cell and t-cell[0]<=2.5 else None
                w.writerow([wall,f'{t:.6f}',f'{u:.2f}',f'{i:.1f}',f'{power:.2f}',soc,f'{discharge:.6f}',f'{regen:.6f}',f'{discharge-regen:.6f}',gap, f'{odo:.1f}' if fresh else '', speed if fresh else '', f'{odo-odo_start:.1f}' if fresh else '', f'{t-odo_t:.3f}' if odo_t is not None else '',f'{ah_out:.6f}',f'{ah_in:.6f}',f'{ah_out-ah_in:.6f}',f'{u/12:.4f}',f'{(u/12-cv)*1000:.1f}' if cv is not None else '']+extras)
                if t-last_print>=1:
                    motion = f'  {odo:.1f} km  {speed} km/h' if fresh else ''
                    motion += f'  cell? {cv:.2f} V' if cv is not None else ''
                    print(f'{t:8.1f}s  {u:5.2f} V  {i:+6.1f} A  {power:+7.1f} W  SOC {soc}%  net {discharge-regen:.2f} Wh{motion}',flush=True); last_print=t
        except KeyboardInterrupt:
            print('\nCapture stopped.')
        finally:
            # Interrupt monitoring, without transmitting a CAN diagnostic request.
            s.write(b'\r')
            print(f'{count} samples; {gaps} integration gaps; net {discharge-regen:.3f} Wh')

if __name__=='__main__':
    main()
