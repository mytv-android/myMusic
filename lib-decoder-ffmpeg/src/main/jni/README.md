# FFmpeg audio decoder extension

This module vendors the Media3 1.11.1 `decoder_ffmpeg` renderer/decoder (Apache-2.0)
and links it against an audio-only FFmpeg 6.0.1 build (LGPL-2.1-or-later).

## Decoders

`aac`, `aac_fixed`, `aac_latm`, `ac3`, `eac3`, `alac`, `ape`, `dca`, `truehd`,
`mlp`, `wmav1`, `wmav2`, `wmapro`, `wmalossless`, `mp1`, `mp2`, `mp3`, `mp3on4`,
`vorbis`, `opus`, `flac`, `speex`, `amrnb`, `amrwb`, `pcm_mulaw`, `pcm_alaw`,
`adpcm_ima_wav`, `adpcm_ms`, `adpcm_yamaha`, `adpcm_ima_qt`, `gsm`, `gsm_ms`.

No avformat/avfilter/swscale/libass is included: Media3's extractors demux the
container, so this module only provides sample decoders. Containers Media3 does
not extract (for example ASF/WMA files or DSF/DFF) still cannot be played.

## Rebuilding

1. Download `ffmpeg-6.0.1.tar.xz` from https://ffmpeg.org/releases/ and extract
   it to `<module>/src/main/jni/ffmpeg`.
2. Run `build_ffmpeg.sh <module> <NDK> <host-platform> 23 <decoders...>` (see
   the script header; on Windows use Git Bash and
   `host-platform=windows-x86_64`).
3. Build `libffmpegJNI.so` with the NDK CMake toolchain against
   `ffmpeg/android-libs/<abi>/lib{avutil,swresample,avcodec}.a` and the FFmpeg
   headers (the CMakeLists in this directory is the upstream template).
4. Copy the resulting `libffmpegJNI.so` for each ABI into
   `src/main/jniLibs/<abi>/`.

The prebuilt libraries in `src/main/jniLibs/` were built with NDK 27.0.12077973
and `ANDROID_ABI=23`.
