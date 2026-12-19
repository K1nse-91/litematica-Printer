"""Build the two emergency glass atlases and the versioned GUI shaders."""
from pathlib import Path
from io import BytesIO
from PIL import Image
import numpy as np
import re

def atlas(clear):
    # 4x on each axis. Premultiplied downsampling prevents dark transparent fringes.
    y,x = np.mgrid[0:144*4,0:256*4].astype(np.float32)
    x=(x+.5)/4-128
    y=(y+.5)/4-72
    a=np.maximum(np.abs(x)-56,0)
    b=np.maximum(np.abs(y)-0,0)
    d=np.hypot(a,b)-56
    angle=np.arctan2(b*np.sign(y),a*np.sign(x))
    gleam=np.abs(np.cos(angle-.87))**4
    rim=np.clip(2.7-np.abs(d+.5),0,1)
    inner=np.exp(-np.abs(d+10)/3.0)
    top=(72-y)/144
    glow=rim*(.18+.42*gleam+(.24 if clear else 0))+inner*(.28 if clear else .06)
    shade=np.exp(-np.abs(d+6)/2.5)
    prism=np.cos(angle[...,None]*2+np.array([0,2.1,4.2]))
    tint=np.array([175,211,235] if clear else [14,17,23])
    rgb=tint+(top**5*25-shade*21)[...,None]+prism*(glow+inner)[...,None]*26
    rgb+=glow[...,None]*(255-rgb)
    alpha=np.clip((.27 if clear else .68)+glow+shade*.17,0,1)
    outside=d>1
    rgb[outside]=[6,12,25]
    alpha[outside]=(.24*np.exp(-np.maximum(d-3*np.sin(angle),0)/4))[outside]
    rgba=np.dstack((rgb,alpha*255)).clip(0,255).astype('uint8')
    image=Image.new('RGBA',(256,192))
    image.paste(Image.fromarray(rgba).resize((256,144),Image.Resampling.LANCZOS))
    ramp=[[91,204,255],[255,159,217],[255,191,120]] if clear else [[71,197,255],[108,249,215],[186,162,255]]
    y,x=np.mgrid[0:16,0:256]
    light=42*np.exp(-((y-3)/2)**2)-24*(y/15)**3
    band=np.stack([np.interp(x,[0,128,255],channel)+light for channel in zip(*ramp)],axis=2)
    image.paste(Image.fromarray(band.clip(0,255).astype('uint8')),(0,160))
    buf=BytesIO()
    image.save(buf,format='PNG')
    return buf.getvalue()

def shader(stage,version):
    code=Path('island_glass.'+stage).read_text(encoding='utf8')
    if version=='26.3':
        code=code.replace('#version 330','#version 330\n#extension GL_ARB_separate_shader_objects : require')
        code=code.replace('    mat4 TextureMat;\n','').replace('    mat4 ModelViewMat;', '    mat4 ModelViewMat;\n    mat4 TextureMat;')
        slots={'in':0,'out':0}
        def location(match):
            kind=match[1]
            slot=slots[kind]
            slots[kind]+=1
            return f'layout(location = {slot}) '+kind+' '
        code=re.sub(r'^(in|out) ',location,code,flags=re.M)
    return code.encode()
