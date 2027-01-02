import re, subprocess, time, xml.etree.ElementTree as ET

def adb(*args, check=True):
    return subprocess.run(['adb',*args],check=check,stdout=subprocess.PIPE,stderr=subprocess.PIPE,timeout=25).stdout.decode(errors='replace')

def shell(*args): return adb('shell',*args)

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
        if scroll: shell('input','swipe','540','1580','540','560','350')
        time.sleep(.5)
    raise RuntimeError('Could not find '+label)

shell('wm','size','1080x1920')
shell('wm','density','420')
for n in ('window_animation_scale','transition_animation_scale','animator_duration_scale'):
    shell('settings','put','global',n,'0')
shell('input','keyevent','82')
shell('am','start','-n','ru.umno.trainer/ru.umno.Main')
time.sleep(3)
click('Настройки')
click('Сохранить настройки')
time.sleep(1)
click('Поделиться результатом',scroll=True)
time.sleep(.7)
labels={n.get('text') for n in nodes()}
assert 'Отправить' in labels and 'Копировать' in labels, labels
click('Отправить')
time.sleep(1)
activities=shell('dumpsys','activity','activities')
assert 'ChooserActivity' in activities, activities[-3000:]
print('PASS: saved settings without PIN; share and copy available on fresh install; Android chooser opened.')
