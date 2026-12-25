#!/bin/bash
# Jukefin, 2026-12-21. Build the TLS library only, not GnuTLS tools.
set -e
. "$SCRIPT_PATH/include/path.sh"
export CFLAGS="-O2 -fPIC" CXXFLAGS="-O2 -fPIC" CPPFLAGS="-I$prefix_dir/include"
export LDFLAGS="$LDFLAGS -L$prefix_dir/lib" NM=llvm-nm STRIP=llvm-strip LD=ld.lld CC_FOR_BUILD=cc
root=$PWD/..
for dep in gmp nettle libtasn1 gnutls; do
 cd "$root/$dep"
 if [[ -f "$prefix_dir/lib/lib$dep.a" ]]; then continue; fi
 b="_build$ndk_suffix"
 mkdir -p "$b"; cd "$b"
 opts=(--host="$ndk_triple" --build=x86_64-pc-linux-gnu --prefix=/usr/local --libdir=/usr/local/lib --enable-static --disable-shared)
 case $dep in
  gmp) opts+=(--disable-assembly --with-pic);;
  nettle) opts+=(--disable-documentation --disable-assembler --disable-openssl);;
  libtasn1) opts+=(--disable-doc --disable-valgrind-tests);;
  gnutls) opts+=(--disable-doc --disable-tests --disable-cxx --disable-tools --disable-libdane --disable-nls --without-p11-kit --without-tpm --without-tpm2 --without-idn --without-zlib --without-brotli --without-zstd --with-included-unistring --with-default-trust-store-dir=/system/etc/security/cacerts);;
 esac
 printf 'TLS stage: %s %s\n' "$dep" "$ndk_triple"
 ../configure "${opts[@]}"
 case $dep in
  libtasn1) make -C lib -j"$cores"; make -C lib DESTDIR="$prefix_dir" install;;
  *) make -j"$cores"; make DESTDIR="$prefix_dir" install;;
 esac
done
pkg-config --static --libs gnutls
