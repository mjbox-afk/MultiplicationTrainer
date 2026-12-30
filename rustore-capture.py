import os, re, subprocess, time, xml.etree.ElementTree as ET
from pathlib import Path
import struct
out=Path(os.environ['RUNNER_TEMP'])/'rustore-screenshots'
out.mkdir(parents=True,exist_ok=True)
package='ru.umno.trainer'

def adb(*args, check=True):
    return subprocess.run(['adb',*args],check=check,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=25).stdout

def shell(*args):
    return adb('shell',*args)

def nodes():
    adb('shell','uiautomator','dump','/sdcard/window.xml',check=False)
    return list(ET.fromstring(adb('shell','cat','/sdcard/window.xml')).iter('node'))

def click(label, scroll=False):
    for i in range(5):
        try:
            for n in nodes():
                if n.get('text')==label or n.get('content-desc')==label:
                    x,y,X,Y=map(int,re.findall(r'\d+',n.get('bounds')))
                    if X>x and Y>y:
                        shell('input','tap',str((x+X)//2),str((y+Y)//2))
                        return
        except (ET.ParseError, subprocess.SubprocessError, ValueError):
            pass
        if scroll:
            shell('input','swipe','540','1580','540','560','350')
        time.sleep(.4)
    raise RuntimeError('Could not find '+label)

def launch(clean=False):
    shell('am','force-stop',package)
    if clean: shell('pm','clear',package)
    shell('pm','grant',package,'android.permission.POST_NOTIFICATIONS')
    shell('am','start','-n',package+'/ru.umno.Main')
    time.sleep(2)

def shot(name,wait=.6):
    time.sleep(wait)
    raw=adb('exec-out','screencap','-p')
    assert raw.startswith(b'\x89PNG\r\n\x1a\n')
    assert struct.unpack_from('>II',raw,16)==(1080,1920)
    assert 5000 < len(raw) < 3*1024*1024
    (out/(name+'.png')).write_bytes(raw)
    print(name,len(raw),flush=True)

shell('wm','size','1080x1920')
shell('wm','density','420')
for n in ('window_animation_scale','transition_animation_scale','animator_duration_scale'):
    shell('settings','put','global',n,'0')
shell('settings','put','system','font_scale','1.0')
shell('cmd','uimode','night','no')
shell('input','keyevent','82')
launch(True)
shot('01-home')
click('Начать тренировку')
shot('02-daily',.45)
launch(True)
click('Другие режимы',scroll=True)
shot('03-modes')
click('Найди множители')
shot('04-find-factors',.45)
launch(True)
click('Статистика',scroll=True)
shot('05-statistics')
launch(True)
click('Настройки')
shot('06-settings')
print('Captured actual release UI:',out)
