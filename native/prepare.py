#!/usr/bin/env python3
"""Jukefin 2026-12-21: prepare a pristine Wholphin extensions 0.2.4 tree on Linux."""
from pathlib import Path as P
import hashlib,json,shutil,subprocess as sp,sys
here=P(__file__).resolve().parent
tree=P(sys.argv[1]).resolve()
native=tree/'wholphin-mpv/src/native'
dep=tree/'wholphin-mpv/build/libmpv/deps'
def git(path,*args):
    return sp.check_output(['git','-C',path,*args],text=True).strip()
def edit(path,old,new):
    data=path.read_text()
    if data.count(old)!=1: raise RuntimeError(str(path))
    path.write_text(data.replace(old,new))
if git(tree,'rev-parse','HEAD')!='cbb4af14c8e61845440ef2281096fc05e8976027' or git(tree,'status','--porcelain') or dep.parent.exists():
    raise SystemExit('Use a fresh wholphin-extensions v0.2.4 checkout.')
dep.mkdir(parents=True)
pins={
    "dav1d": [
        "https://github.com/videolan/dav1d",
        "1.5.4",
        "54706fc6bc0cdecab7e9593974a4039cc038fca7"
    ],
    "ffmpeg": [
        "https://github.com/FFmpeg/FFmpeg",
        "n9.0",
        "d32b387f2b0a484599d4587d651891f0c63c4238"
    ],
    "freetype2": [
        "https://gitlab.freedesktop.org/freetype/freetype.git",
        "VER-2-14-1",
        "526ec5c47b9ebccc4754c85ac0c0cdf7c85a5e9b"
    ],
    "libass": [
        "https://github.com/libass/libass",
        "0.17.5",
        "4a05d8127f525943ebf45fdc6497c9e665947f0d"
    ],
    "libplacebo": [
        "https://github.com/haasn/libplacebo",
        "v7.360.1",
        "cee9b076f2c63104ccfd497fa79c39a867293ec4"
    ],
    "mpv": [
        "https://github.com/mpv-player/mpv",
        "v0.41.0",
        "41f6a645068483470267271e1d09966ca3b9f413"
    ]
}
for name,(url,tag,commit) in pins.items():
    sp.run(['git','clone','--depth=1','--recursive','--branch',tag,url,dep/name],check=True)
    if git(dep/name,'rev-parse','HEAD')!=commit: raise RuntimeError('Unexpected revision: '+name)
for name,(url,sha) in json.loads((here/'dist.json').read_text()).items():
    file=dep/url.split('/')[-1]
    sp.run(['curl','-fsSL','--proto','=https','-o',file,url],check=True)
    if hashlib.sha256(file.read_bytes()).hexdigest()!=sha: raise RuntimeError('Bad hash: '+name)
    (dep/name).mkdir()
    sp.run(['tar','xf',file,'--strip-components=1','-C',dep/name],check=True)
edit(native/'include/depinfo.sh','dep_ffmpeg=(mbedtls dav1d)','# Jukefin 2026-12-21: GnuTLS replaces mbedTLS.\ndep_gnutls=()\ndep_ffmpeg=(gnutls dav1d)')
ff=native/'scripts/ffmpeg.sh';edit(ff,'jni,mediacodec,mbedtls,libdav1d','jni,mediacodec,gnutls,libdav1d');edit(ff,'--enable-{gpl,version3}','--enable-gpl --disable-version3 --disable-nonfree --pkg-config-flags=--static');edit(ff,'args=(','# Jukefin 2026-12-21: use GnuTLS and keep the GPLv2 path.\nargs=(')
f=tree/'wholphin-mpv/src/main/java/com/github/damontecres/wholphin/mpv/MpvPlayer.kt'
a='        MPVLib.create(context)'
s=f.read_text();assert s.count(a)==1 and '"tls-verify"' not in s
f.write_text(s.replace(a,a+'\n        // Jukefin 2026-12-21: authenticate HTTPS playback connections.\n        MPVLib.setOptionString("tls-verify", "yes")'))
target=native/'scripts/gnutls.sh'
shutil.copyfile(here/'gnutls.sh',target)
target.chmod(0o755)
print('Native source prepared. Run buildall.sh for each architecture as described in DEVELOPMENT.md.')
