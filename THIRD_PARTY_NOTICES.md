# Third-party notices

## Media3 FFmpeg audio extension

- Upstream: https://github.com/androidx/media/tree/1.11.1/libraries/decoder_ffmpeg
- License: Apache License 2.0 for the Java renderer/decoder and JNI wrapper; FFmpeg 6.0.1 is licensed under LGPL-2.1-or-later, with the upstream license text bundled at `lib-decoder-ffmpeg/src/main/jni/COPYING.LGPLv2.1`.
- Location: `lib-decoder-ffmpeg`
- Usage: a trimmed, audio-only FFmpeg build (no avformat/avfilter/swscale/libass) is statically linked into `libffmpegJNI.so`; `FfmpegAudioRenderer` is used as a fallback when the platform decoder cannot handle a track. The exact decoder list and build script are in `lib-decoder-ffmpeg/src/main/jni/` so the LGPL library can be rebuilt and relinked from source.

## Monkey's Audio SDK

- Upstream: https://www.monkeysaudio.com/developers.html
- Version included: 13.51 SDK (`MAC_1351_SDK.zip`)
- License: BSD 3-Clause; the upstream license text is bundled at `lib-decoder-ape/src/main/jni/mac/License.txt`.
- Location: `lib-decoder-ape/src/main/jni/mac`
- Usage: APE is not supported by Android or Media3, so `lib-decoder-ape` feeds Monkey's Audio frames to this decoder through a small JNI layer. The vendored copy disables compression (`APE_SUPPORT_COMPRESS`) and keeps only the decompression path.

## music-lib

- Upstream: https://github.com/guohuiyuan/music-lib
- Revision included: c7e268f17787331f88165293b66cb873922b8798
- License: GNU Affero General Public License v3.0
- Location: third_party/music-lib

The vendored Go source is retained as the reference for the Kotlin native port in `app/src/main/java/com/github/mytv/music/data/native`. This includes the word-timing lyric conversions ported from `lyrics/lyrics.go` (`ParseLRC` / `ParseYRC` / `ParseQRC` / `ParseKRC` / `ConvertVerbatimLRC` → the verbatim-LRC output in `QQProvider.kt`, `KugouProvider.kt`, `NetEaseProvider.kt`), the `spotify/` package (anonymous Web Player search, the public-embed and chart-mirror fallbacks, the Web API credential/token flow → `SpotifyProvider.kt`), and the audio-quality ladders from `model/quality.go` plus each platform's `quality.go` (`AudioQuality` / `AudioQualityOption` / `NormalizeAudioQuality`, the per-platform candidate ladders, and the "never silently downgrade a requested tier" rule → `AudioQuality.kt` and the per-provider `availableQualityOptions` / `downloadUrlWithQuality`). The Kotlin port is a derivative work distributed under AGPL-3.0. Modifications must retain this notice and the AGPL-3.0 terms.

### QQ Music authenticated vkey requests

`QQProvider.kt` sends the Web `musicu.fcg` / `music.vkey.GetVkey` request with the account `uin` in both `comm` and `param`, plus `g_tk` / `g_tk_new_20200303` derived from `qm_keyst` (or `qqmusic_key`). A request body with `uin=0` is kept only for anonymous access; sending it alongside a logged-in cookie makes QQ treat the request as anonymous and caps playback at 128 kbps. This request contract follows SPlayer-Next's QQ Music authentication fixes (`electron/main/apis/qqmusic/modules/song_url.ts`, commits `e417cd42c48fd0f76e1fd41834973bd977d34817` and `485b9918c4bf38e12df68213294e129eafe6499e`) and the credential fields documented by `L-1124/QQMusicApi`. No source code from those projects is bundled here.

### QQ Music desktop search

`QQProvider.kt` searches songs, albums and artists through `POST https://u.y.qq.com/cgi-bin/musicu.fcg` with `music.search.SearchCgiService` / `DoSearchForQQMusicDesktop`. The request field names, desktop `comm` values and 37-character `searchid` shape were cross-checked against LX Music Desktop's `src/renderer/utils/musicSdk/tx/musicSearch.js` and MergeMusic's `backend/search.py`; no source code from those projects is bundled here.

### Spotify additions beyond the vendored Go reference

`SpotifyProvider.kt` carries two things the vendored `spotify/` package does not have, both recovered from Spotify's own web player rather than from music-lib:

- The `fetchPlaylistMetadata` / `fetchPlaylistContents` persisted queries (sha256 `21ea11a6ac75a5f3e01fd365d29c18e0a4a8b7dc09f89bbb5d73910190c6acaf`, taken from `web-player.<hash>.js` on `open.spotifycdn.com`), which return a playlist's cover and owner plus one page of tracks with each track's own `albumOfTrack.coverArt`. Without them an anonymous playlist listing can only stamp the playlist's cover onto every track.
- A `throwOnError` switch on `NativeHttp`, because a client that throws on every non-2xx response can never act on the status code — Spotify's 401 token refresh, 429 backoff and fall back to the public embed all need to read it.

## MySpotify (Spotify full-track playback protocol)

- Upstream: https://github.com/margbug01/MySpotify
- License: GNU Affero General Public License v3.0
- Usage: reference for the signed-in Spotify Web Player full-track path in `data/native/SpotifyProvider.kt`, `data/native/SpotifyDrmSession.kt` and `playback/SpotifyWidevineDrm.kt` (AGPL-3.0 derivative works):
  - the `/api/token` account identity (`sp_dc` cookie jar, `productType=web_player`, TOTP, `clienttoken.spotify.com` client token) from `internal/spotify/account.go` and `totp.go`;
  - `GET spclient.wg.spotify.com/track-playback/v1/media/spotify:track:<id>?manifestFileFormat=file_ids_mp4&manifestFileFormat=file_ids_mp4_dual`, the 128k/256k file selection, and `GET /sneaktables/v2/hls/1/<file_id>/audio.m3u8` from `internal/spotify/media.go` / `media_other.go`;
  - the Widevine licence endpoint `POST spclient.wg.spotify.com/widevine-license/v1/audio/license` and `GET .../application-certificate`, with the `client-token` / `Authorization` / `Referer` request shape, from `internal/player/web.go` and `drm_other.go`;
  - the cenc/cbcs determination from the init segment's `schm` box (MySpotify's `internal/player/cenc.go`), used to rewrite the HLS `METHOD` for Media3.
  Decryption and key handling stay inside the device's own Widevine CDM in both projects; no keys or plaintext audio pass through the app.

## LX Music custom-source runtime / QuickJS

- Upstream: https://github.com/lyswhut/lx-music-mobile
- Reference revision: 0669d1b6d419967822ff52ec06e50b9613bfd136 (2026-11-17)
- License: Apache License 2.0; the upstream license text is bundled at `app/src/main/assets/lx/LICENSE`.
- Bundled source: `app/src/main/assets/lx/user-api-preload.js` is the official mobile `android/app/src/main/assets/script/user-api-preload.js`, vendored with the attribution header and one local change: the `inited` capability table passes the script's declared `qualitys` through unfiltered instead of cropping them to the officially supported tiers — lxserver-style pass-through. It supplies the LX `request` / `inited` / `updateAlert` event bridge, Buffer and crypto helpers, timers, and the restricted JavaScript global environment.
- Native host: `data/lx/LxScriptEngine.kt`, `LxSources.kt`, and the related Kotlin files implement the Android/OkHttp host, source metadata persistence, platform song-field mapping, validation, playback fallback, and settings UI around that preload. The native bridge follows the official mobile protocol (`QuickJS.java`, `UserApiModule.java`, and `src/core/init/userApi/request.js`).
- JavaScript engine: `wang.harlon.quickjs:wrapper-android:2.4.0` from https://github.com/HarlonWang/quickjs-wrapper (Apache License 2.0), the same wrapper used by LX Music mobile. `lib-runtime-lx` calls the wrapper's exported QuickJS `JS_SetInterruptHandler` ABI so timed-out or closed scripts can be interrupted before their context is destroyed.
- `https://github.com/pdone/lx-music-source` is linked as a user-facing catalog only. No script from that repository is bundled or executed unless the user explicitly imports it. Imported scripts remain in the app's private local storage and are not included in music-library sync.

## SodaM / libresoda

- Upstream: https://github.com/sodahub-org/sodam and https://github.com/sodahub-org/libresoda
- License: GNU Affero General Public License v3.0
- Usage: reference for the Soda Music signer service protocol (`POST /sign`, its `device_id` response field, `x-helios` / `x-medusa`, `X-SS-STUB`), the signed `POST /luna/pc/track_v2` stream flow, and the local spade / CENC AES-CTR decryption. The Kotlin implementations in `data/native/SodaProvider.kt` and `data/native/SodaDecrypt.kt` are derivative works distributed under AGPL-3.0.
- Default signer service: myMusic ships with SodaM's public signer instance as its default (`SodaProvider.DEFAULT_SIGNER_URL` / `DEFAULT_SIGNER_TOKEN`, the same instance the SodaM desktop client uses by default), used with the author's permission. The setting can be pointed at a self-hosted instance or switched off in `设置 › 平台账号 › 汽水播放签名器`.
- Brand asset: the SodaM logo in `app/src/main/res/drawable-*/ic_sodam_logo.png` and `docs/images/sodam-logo.png` is the upstream `crates/sodam/assets/brand/sodam-logo.svg`, used for the "Powered by SodaM" attribution in the app and README.
- QR login: the in-app Soda Music QR login bundles the security host page from libresoda's `tools/qishui-signer/security/` verbatim in `app/src/main/assets/soda/security/` (`security_host.html`, `sdk-glue.js`, `bdms.js`, `react.js`, `react-dom.js`, unmodified), plus `soda_verify.html`, an adaptation of libresoda's security host for the second-verification window (AGPL-3.0 derivative). `security_host.html` is libresoda's AGPL-3.0 code; `sdk-glue.js` and `bdms.js` are Soda Music's official web security SDK (obfuscated, redistributed as-is by libresoda); `react.js` / `react-dom.js` are React under MIT. They run inside WebViews given the `https://api.qishui.com/` origin (`data/native/SodaQrSigner.kt`); the passport request state machine in `data/native/SodaQrLogin.kt` is a Kotlin port of libresoda's `src/soda/qr_login.rs` (AGPL-3.0, derivative work).
- Play reporting: `data/native/SodaPlayReport.kt` and `data/playreport/PlayReportHub.kt` are Kotlin ports of the playback-report state machine and message construction in libresoda's `src/soda/report.rs` + sodam's `crates/sodam-core/src/play_report.rs` (AGPL-3.0, derivative works). Covered upstream behaviour: the applog channel (`POST https://mcs.zijieapi.com/v1/json`, events `audio_play` / `player_metrics(progressed)` / `audio_over` / `audio_finish` / `player_metrics(finish)`, `X-SS-STUB` = uppercase MD5 of the body, `params` and `header.custom` serialized as JSON strings), the play-count channel (`POST /luna/pc/action`, `action_type=play`), the recently-played write (`POST /luna/pc/me/recently-played-media`), and the `played_media` array sent with `/luna/pc/feed/song-tab` (the channel the official client uses to report listening time). Reporting is on by default and can be switched off in `设置 › 播放上报`.
- Soda write / read capabilities aligned with libresoda at commit `b60422e` (2026-11-26) and sodam at `2736d63` (2026-11-27). Each module below is a Kotlin port of the same-named upstream file (AGPL-3.0, derivative works); request bodies, field names, endpoint paths and the offline judgement rules are taken from them:
  - `data/native/SodaPlaylistEdit.kt` ← `src/soda/playlist_edit.rs`: playlist create / rename / privacy / delete / append / delete media / sort (the sort path is the non-PC `/luna/me/playlist/media/sort`; the PC variant 404s) / sensitive-word check (`GET /luna/me/playlist/wordcheck`, `is_passed` inverted) / external-playlist import. Two upstream findings are load-bearing: a **successful** `CreatePlaylist` / `UpdatePlaylistInfo` response carries **no** `status_code` (only errors do), so a missing field must count as success; and the playlist name is capped at **30 characters** by the server (`ERR_INVALID_PARAM` = 1000004), which is why the limit is enforced locally.
  - `data/native/SodaCollection.kt` ← `src/soda/collection.rs`: collecting / uncollecting tracks (「我喜欢的音乐」), playlists, albums and artists, plus reading 「我收藏的」 (`/luna/me/collection/mixed`, with the array parameter encoded as repeated `item_types` keys, matching the official client). An empty favourites list comes back **without** the `mixed_collections` field, so it is parsed as an empty list rather than a failure.
  - `data/native/SodaArtistApi.kt` ← `src/soda/artist.rs`: artist detail / tracks / albums (`GET /luna/pc/artists/{id}[/tracks|/albums]`). Upstream returns these as raw JSON; the typed mapping here is this project's own, using the field names the official client sends.
  - `data/native/SodaResumableDownload.kt` ← `src/soda/{resume,fetch,part_record,staged}.rs`: the resume decision (a 200 always rewrites; a key change restarts; a 416 with an unknown range and a matching total means complete; a 206 must start exactly at the local byte count; anything else restarts without `If-Range`), the `{target}.part` / `{target}.part.meta` naming and record format, and the "keep the partial file for the next attempt" failure policy. The lock file is deliberately not ported — on Android a single process rarely downloads the same track twice, and leftover parts are pruned by the existing cache eviction.
  - `data/native/SodaQrHttpGateway.kt` ← libresoda's post-`8d35f59` QR-login transport: the passport requests are sent as **plain HTTP** (no Chromium, no `a_bogus`, no `x-helios` / `x-medusa`, because those would collide with the QR session's own `device_id`), the login state is harvested from `Set-Cookie` on the poll and the `redirect_url` hop, and each QR gets its own cookie jar (upstream's `session_key`) so concurrent QR codes cannot rate-limit each other. libresoda deleted its whole `cdp_signer` module in that commit; this project keeps the WebView signer (`SodaQrSigner.kt`) only for the second-verification window (`error_code=2046`), which still needs a real browser environment for the official verify component.
  - Login-session lifetime, aligned with `libresoda/docs/QR-LOGIN.md` and sodam's `config.rs`: the passport device identity (`device_id` 16 digits / `install_id` 15 digits, first digit non-zero, generated by `QrDevice::generate()`) is **persisted** in this app's settings (`SettingsStore.sodaLoginDevice`, defaulting to a fresh pair) and injected into every QR session, because the passport service risk-controls by `device_id` and only issues `odin_tt` to an identity it has seen before — upstream's finding is that a fresh random device per QR both trips `error_code=7` and yields a short-lived session. The identity survives sign-out and is rotated only by the explicit "重置登录设备" action in 设置 › 平台账号 › 汽水播放 (sodam's `login_device_id` has the same rule). The whole set travels with the sync file as `SyncSnapshot.sodaIdentity` — passport identity, play-report fingerprint (`sodaReportDeviceId`) and the change timestamp together — because it and the login cookie in `SyncSnapshot.cookies` are **one credential**: the passport service risk-controls by `device_id`, issues `odin_tt` to it, signs the session to it, and the business requests carry yet another fingerprint (`pcAppParams` / `ensureSignerCredentials` / `localAppCredentials` fall back to the play-report one when no signer is configured), so a second device must present the same set — a cookie signed for one identity presented alongside a different one is exactly the shape risk control looks for. Merging is last-write-wins on the change timestamp (a rotation writes a newer one), so an old file can neither drop nor roll back a newer identity in an automatic merge; a blank play-report fingerprint (the other device never enabled play reporting) is unioned in rather than allowed to erase a real one, since losing it would drop the business requests back to a fresh device id per request. Upstream keeps these per install (sodam has no sync at all); sharing them here is a deliberate divergence, on the grounds that the cookie is already shared. `create_qr`'s `is_frontier` is stored on the session and echoed verbatim by every `check_qrconnect` poll and by the `isResend=true` re-send after second verification (hard-coding it, as this app used to, makes the server treat the session as abnormal). Expired-login detection follows sodam's `failure.rs`: business codes `7` / `401` / `403` (and HTTP `401` / `403`) mean "sign in again", surfaced as `SodaLoginExpiredException` so the account card can say 登录已过期 · 请重新扫码 and the playback failure can lead with the same message; upstream deliberately does **not** auto re-login, keep the session alive, or clear the cookie on failure, and neither does this app.
  - Membership level on the account card comes from `/luna/pc/me`'s `my_info.is_vip` / `my_info.vip_stage` (`vip` / `svip`), the judgement upstream `account.rs::is_vip_account` prefers over "can the probe track fetch a full stream", which mis-detects SVIP accounts as non-members.
  - `data/native/SodaDecrypt.kt` additionally provides a streaming variant (`decryptAudioTo`) of the byte-identical whole-file decryptor: peak memory drops from "ciphertext + full copy + plaintext buffer" to "ciphertext + one sample", following libresoda's `crypto.rs::decrypt_stream`. The whole-file function is kept as the regression oracle.
  - Search moved to the signed PC comprehensive endpoint: since 2026-11 the Android `/luna/search/{type}` returns `{"extra":{"empty_search":1}}` (or an empty body) for unsigned requests, so `SodaProvider` now calls `GET /luna/pc/search/all` with a per-request application signature (upstream `search.rs::fetch_pc_search_all`) and keeps the Android path as the no-signer fallback.
  - Endpoints ported without a dedicated module: my-playlists (`GET /luna/pc/me/playlist`), recommend-playlists (`GET /luna/me/playlist/recommend`), PC album detail (`GET /luna/pc/albums/{id}`, used ahead of the share-page scrape), recently-played read / delete, `POST /luna/pc/media-stats`, the music wall (`POST /luna/me/music_wall`), search suggestions (`/luna/pc/sug`) and hot words (`/luna/suggest-words/{type}`), and the pre-play check (`POST /luna/pc/mcheck`).

## Other platforms' play reporting (protocol only)

The playback-report state machine in `data/playreport/BasePlayReporter.kt` is shared by all platforms; each platform's message construction was written against the protocols below. No upstream source code is bundled for these — only the HTTP contracts, reverse-engineered from the official clients' public web bundles:

- **NetEase Cloud Music** (`data/playreport/NetEasePlayReport.kt`): `POST https://clientlog.music.163.com/eapi/feedback/weblog`, eapi envelope (AES-128-ECB, key `e82ckenh8dichen8`), the `startplay` / `play` log actions, and the `os=osx` client identity. The eapi encryption reuses `NativeCrypto.encryptEApi`, already present for NetEase stream URLs. Reference: NeteaseCloudMusicApiEnhanced issue #167 and `GuitaristRin/Ncrust` (`player/PlayReporter.kt`, `network/crypto/EapiCrypto.kt`).
- **QQ Music** (`data/playreport/QQPlayReport.kt`): the play-duration image beacon `GET https://stat6.y.qq.com/pc/fcgi-bin/cgi_music_webreport.fcg` and the play-event report `POST https://stat6.y.qq.com/sdk/fcgi-bin/sdk.fcg`, reverse-engineered from `y.qq.com`'s player bundle.
- **Kuwo Music** (`data/playreport/KuwoPlayReport.kt`): the internal telemetry endpoint `POST https://log.kuwo.cn/music.yl`, reverse-engineered from `h5s.kuwo.cn`'s player bundle.
- **Qianqian / Taihe Music** (`data/playreport/QianqianPlayReport.kt`): the tracking pixel `GET https://click-qianqian.91q.com/v.gif`, reverse-engineered from `static1-qianqian.91q.com`'s player SDK bundle.
- **Migu Music and JOOX**: no publicly implementable play-report endpoint was found (Migu's upload goes through its UEM/Amber front-end monitoring platform with a non-public AES key; JOOX's goes through the Tencent Cloud Aegis SDK). Nothing is implemented for them.

All of these channels are best-effort: they carry no user-identifying data beyond what the platform already receives for the same account, they fail silently, and they can be switched off entirely in `设置 › 播放上报`.

## Platform playlist writes (protocol only)

Editing a bound platform playlist, and the 收藏同步 writes that mirror a local favorite into the platform account, use the following unofficial write contracts. No upstream source code is bundled for these; the Kotlin implementations are written against the request formats documented by the referenced projects.

- **NetEase Cloud Music** (`data/native/NetEaseProvider.kt`): `POST https://music.163.com/api/playlist/manipulate/tracks` (`op=add|del`, `pid`, `trackIds`, `imme`) and the Web API's `__csrf` cookie. Reference: NeteaseCloudMusicApi's `module/playlist_tracks.js`.
  The single-track like / heart write behind 收藏同步 is `POST https://interface.music.163.com/eapi/song/like` (`trackId`, `userid`, `like`, `e_r`) inside an eapi envelope, carrying an iPhone client `header` (`appver` 9.0.90, `os` iphone) plus the `MUSIC_U` / `__csrf` cookies; the signed-in account is read from `weapi/nuser/account/get`.
- **QQ Music** (`data/native/QQProvider.kt`): `musicu.fcg` module `music.musicasset.PlaylistDetailWrite` (`AddSonglist` / `DelSonglist` / `SeqSonglist`), with `dirId`, `tid`, and `v_songInfo` / `v_songPair`. When the cookie carries a `musickey` / `qm_keyst` the same module is written over the Android channel (`req_0`, `authst`) instead of the PC channel (`req_1`, `g_tk` from the session `skey`); either way `tid` and `dirName` are the account's own, and a `tid` of 0 is rejected with 500026. Reference: https://github.com/L-1124/QQMusicApi (`qqmusic_api/modules/songlist.py`) and https://github.com/jsososo/QQMusicApi (`routes/songlist.js`, legacy fcgi endpoints).
- **Kugou Music** (`data/native/KugouProvider.kt`): cloud playlist service `/cloudlist.service/v6/add_song`, `/v4/delete_songs`, `/v1/modify_song_sort`, using the Android signature and the cloudlist AES/RSA envelope. Reference: https://github.com/MakcRe/KuGouMusicApi (`module/playlist_tracks_add.js`, `playlist_tracks_del.js`, `playlist_tracks_sort.js`).

These are best-effort unofficial interfaces. They are only used when the user is signed in to that platform and either explicitly edits a bound playlist that belongs to the signed-in account or has turned 收藏同步 on for that source.

## libmssdk (protocol only)

- Upstream: https://github.com/sodahub-org/libmssdk
- License: MIT License (the repository's own source); the official `bdms.node` / `metasecml.dll` binaries are proprietary and are not included or redistributed by myMusic.
- Usage: reference for the signer service HTTP contract (`/sign`, the `device_id` field it returns, `BUSY` / `RATE_LIMITED` error codes) and health endpoints. `GET /config` was removed upstream; myMusic no longer calls it. No libmssdk code or binary is bundled.

## 跨平台设备身份审计（2026-11-27）

对 17 个平台侧的「账号设备身份 / 指纹」逐一核对后，只有三处动手，其余保持原状：

- **酷狗音乐**：`KUGOU_API_GUID` / `KUGOU_API_MID` / `KUGOU_API_MAC` / `KUGOU_API_DEV` 四件套原来在 `createLogin` 和**每一次** `checkLogin` 轮询里重新生成（一次扫码最多 42 次），二维码用身份 X 建、轮询用 Y/Z/W，最后落盘的是最后一次那份零历史身份，而 `registerLoginDevice` 再拿它去 `risk/v2/r_register_dev` 换 dfid。现在种子落盘（`SettingsStore.kugouLoginDevice`，优先认已登录 Cookie 里那份 GUID），四个字段由 `KugouProvider.kugouLoginDeviceFields` 从种子确定性推导（GUID 补上和随机那份相同的 UUID 版本/变体位；未注入时那份随机身份也在进程内 memo，注入晚几十毫秒也不会让一次登录里出现两台设备）。**不新增同步字段**——GUID 本来就在 cookie 串里，跟着 `SyncCookie` 按 provider LWW 走。dfid 兜底值也改成种子派生（`kugouSeedDfid`，24 位大写十六进制，形状与随机那份一致），粘贴来的 cookie 缺 dfid 时不再每请求换一个。
- **网易云音乐播放上报（weblog）**：这个设备号是直接拼进 Cookie 头和 `MUSIC_U` 一起发出去的，服务端按它把同一个账号的播放归并成「最近播放 / 听歌排行」。`MUSIC_U` 跟着 `SyncCookie` 跨设备同步，设备号却是每进程一个随机 32 位串（`resolveDeviceId` 里「读 cookie 里的 deviceId」是死分支：扫码登录只回 `MUSIC_U` / `__csrf`）。现在落盘（`SettingsStore.neteaseWeblogDevice`）并作为 `SyncSnapshot.neteaseIdentity` 随同步走，LWW 按变化时间戳；`osver` 同时固定成常量，与 `os=osx` 和桌面 UA 对齐（原来报真机 Android 版本，两台设备对同一账号自相矛盾）。
- **music.op.wiki（MHub）**：`device_id` 原来每进程一个 UUID，只在 `password/login` 的 body 里上报一次。落盘复用（`SettingsStore.mhubLoginDevice` + `MHubProvider.configureLoginDevice`），但**不进同步文件**——它不在同步的那串 cookie 里，`mhub_session` 单独就能用，同步反而会让所有安装共用一个 device_id。

其余平台判定为 no_change，理由摘要：QQ（vkey 的 guid 每请求自洽、登录不依赖任何设备字段）、QQ 埋点与酷我（匿名接口、只影响对侧统计，落盘反而更糊）、千千 / 咪咕 / JOOX / 5sing / Jamendo（无账号体系或无任何设备身份字段，`channel` / `UA` / `wmid` 全是编译期常量，所有安装完全同形）、B 站（`buvid3` 本来就住在 cookie 串里，天然随之同步，登录也不依赖它）、Apple Music（请求头只有 developer token / `media-user-token`，没有任何设备指纹；`storefront` 没同步是「账号属性」而非设备身份问题）、Spotify（匿名 Web Player 三件套 `sp_t` + `device_id` + `Client-Token` 45 分钟原子替换，纯内存自洽）、Subsonic（协议侧只有常量 `c` / `v`，账号整条 JSON 已在同步里）、洛雪自定义音源（宿主侧不注入任何设备身份；脚本登录态不落盘是真缺口，但修法是给脚本一个按 source id 落盘的 cookie jar，且同步它等于把一台设备的登录态广播到所有设备，需单独评估）。

两条跨平台噪声，都不是同步缺口，本次不动：`randomIp=true` 让同一账号每请求换一个随机国内 IP（网易云 / QQ / B 站二维码），以及网易云 `deviceId="pyncm!"`、QQ `udid`/`QIMEI36="0"`、JOOX `wmid`、B 站匿名 `buvid3` 这些全网共用常量——要动都得单独立项并先拿到失败样本。

## ncm-afp / NeteaseCloudMusicApi (NetEase song recognition)

- Upstream demo: https://github.com/c55403225/ncm-afp (the original mos9527/ncm-afp repository is no longer available)
- Bundled copies: `app/src/main/assets/songrec/afp.js` and `afp.wasm.js`, taken verbatim from NeteaseCloudMusicApi's `public/audio_match_demo/` (NeteaseCloudMusicApi: MIT License, https://github.com/Binaryify/NeteaseCloudMusicApi).
- License: the fingerprint JavaScript / WASM assets carry no explicit license declaration upstream. They are included unmodified for the NetEase song-recognition feature.
- Usage: computes the NetEase audio-match fingerprint (`algorithmCode=shazam_v2`) from exactly 3 seconds of 8 kHz mono PCM inside an off-screen WebView (`recognize/NeteaseFingerprinter.kt`). The matcher endpoint itself is an unofficial API reverse-engineered from NetEase's official browser extension.

## Kugou stream resolution (protocol only)

- Upstream references: https://github.com/MakcRe/KuGouMusicApi (MIT License, `module/privilege_lite.js`, `module/song_url.js`, `module/song_url_new.js`, `module/song_auth.js`), https://github.com/YOLOk0i/Mineradio-KugouConcept (GPL-3.0, `kugou-api.js`), https://github.com/hoowhoami/EchoMusic (GPL-3.0), https://github.com/lyswhut/lx-music-desktop (`src/renderer/utils/musicSdk/kg/musicInfo.js`).
- Usage: reference for the Concept Edition (`appid=3116`) playback contract implemented in `data/native/KugouProvider.kt`:
  - `POST https://gateway.kugou.com/v2/get_res_privilege/lite` (`x-router: media.store.kugou.com`, `relate=1`, `behavior=play`, `qualities` list) returns `relate_goods[]` with per-quality `hash`/`level`/`privilege`/`status`/`info`, used to fill missing high-quality hashes and to list available quality tiers without probing every tier with real stream requests.
  - `GET https://gateway.kugou.com/v5/url` (`pid=411`, `quality=128|320|flac|high`, `ppage_id=356753938,823673182,967485191`) and `POST http://tracker.kugou.com/v6/priv_url` (`tracker_param.priv_vip_type=6`, `viptoken` from the login cookie) for VIP streams.
  - `GET https://wwwapi.kugou.com/play/songinfo` (H5 signature, `srcappid=2919`, `clientver=20000`, `appid=1014`) using the Concept Edition token/userid as the primary fallback, and `GET http://m.kugou.com/app/i/getSongInfo.php` (`key=md5(hash + "kgcloud")`, `vip=1|65530`, `album_id`, `userid`, `token`) for the public fallback.
  - Recursive URL picking across response shapes with `_qu128_` / `_qu320_` / `_quflac_` / `_quhigh_` CDN markers, and handling of the `ssa-code` response header plus upstream error codes `20028` / `30020` (secondary verification required, with a short cooldown).
- No upstream source code is bundled; the Kotlin implementation is written against these request formats.

## KuGouMusicApi / MoeKoeMusic (Kugou song recognition protocol)

- Upstream: https://github.com/MakcRe/KuGouMusicApi (MIT License), https://github.com/MoeKoeMusic/MoeKoeMusic
- Usage: reference for the `fingerprint.service/v1/music_trackid_mulit` request format (8 kHz 16-bit mono PCM body plus the Android signature). The Kotlin implementation in `data/native/KugouProvider.kt` (`matchAudio`) is written against the protocol; no upstream code or binary is bundled.

## Kugou accompaniment matching (protocol only)

- Upstream: https://github.com/MakcRe/KuGouMusicApi (MIT License), `module/audio_accompany_matching.js`
- Usage: K 歌 asks Kugou's accompaniment service (`nsongacsing.kugou.com/sing7/accompanywan/json/v2/cdn/optimal_matching_accompany_2_listen.do`) for the official accompaniment ("打分伴奏" / "和声伴奏") of the song being sung, using the same sorted-parameter MD5 signature. The Kotlin implementation in `data/native/KugouAccompany.kt` is written against the protocol; no upstream code is bundled.

## Kugou Concept Edition daily "listen for VIP" reward (protocol only)

The Kugou **Concept Edition** client (`com.kugou.android.lite`) runs a daily activity that grants one day of listening VIP. `data/native/KugouWelfare.kt` calls that activity on the signed-in Kugou account, which in this app is already the Concept Edition app id (`appid=3116`) and signing salt, so no second login is involved.

- `POST https://gateway.kugou.com/youth/v1/recharge/receive_vip_listen_song` (`source_id=90139`, `receive_day`, `signature`) — claims the day's listening VIP. `status=1` = claimed, `error_code=131001` = already claimed today, `20028` = account risk-controlled, `20018` = login expired.
- `POST https://gateway.kugou.com/youth/v1/listen_song/upgrade_vip_reward` (`kugouid`, `ad_type=1`) — upgrades the day's reward to Concept Edition VIP. Failure does not affect the claim.
- `GET https://gateway.kugou.com/youth/v1/activity/get_month_vip_record` — the month's claim records, used only to display how many days were claimed this month; when no date can be read out of the response the count is simply not shown.
- `GET https://kugouvip.kugou.com/v1/get_union_vip?busi_type=concept` — Concept Edition (`svip`) / listening (`tvip`) VIP state and expiry.

References: https://github.com/MakcRe/KuGouMusicApi (`module/youth_day_vip.js`, `youth_day_vip_upgrade.js`, `youth_month_vip_record.js`, `youth_union_vip.js`, MIT License), https://github.com/develop202/kgcheckin (`api/module/youth_*.js`), https://github.com/liuran001/MusicBot-Go (`plugins/kugou/concept_client.go`), https://github.com/Linsxyx/KugouMusic.NET (`src/Libraries/KuGou.Net/Protocol/Raw/RawUserApi.cs`), https://github.com/lladlam/MeloX-Android (`docs/KUGOU-LITE.md`). The request formats were cross-checked across these independent implementations; no upstream source code is bundled, and the Kotlin implementation is written against the protocol.

## Apple Music anonymous lyrics proxies

Apple Music no longer returns song lyrics to unauthenticated clients: `amp-api.music.apple.com`'s `include=lyrics` / `with=lyrics` / `extend=lyrics` no longer yields a `relationships.lyrics` resource, and the only remaining anonymous endpoint (`/v1/lyrics/{storefront}/snippet/songs/{id}`) requires a `tk` token that Apple's native apps mint server-side when sharing a lyrics snippet. Full lyrics require a `media-user-token`, i.e. a signed-in Apple Music account, which this app does not have.

`data/native/AppleProvider.kt` therefore has two paths. With a signed-in `media-user-token` it uses Apple's own lyrics sub-resource, `/v1/catalog/{storefront}/songs/{id}/syllable-lyrics` (then `/lyrics`), requested with `extend=ttmlLocalizations` and the `media-user-token` value sent **both** as a request header and as a `Cookie` — sending only the Cookie does not work. The storefront must match the catalogue the song's adam ID belongs to, so it is recorded on each `Song.extra["storefront"]` at search time, falling back to a `storefront=` field in the pasted Cookie and then to `us`. Without a usable token it falls back to community-operated services that relay lyrics using their own signed-in Apple Music accounts. Both paths return Apple's native word-by-word TTML (`itunes:timing="Word"`), which the existing `convertTtmlToLrc` in the same file turns into enhanced LRC — no third-party lyric text is stored or re-serialised by this app.

| Source | Endpoint | Notes |
| --- | --- | --- |
| zarz | `https://api.zarz.moe/apple-music/lyrics?id=<appleMusicId>&v=1` | JSON; TTML in `ttmlContent`. Primary: measured the most reliable of the three. |
| paxsenix | `https://lyrics.paxsenix.org/apple-music/lyrics?id=<appleMusicId>&ttml=true` | Raw TTML text with `ttml=true`. Frequently returns `503`/`502`; falls through when it does. |
| AMLL TTML DB | `https://api.amll.dev/v1/lyrics/get?appleMusicId=<appleMusicId>` | JSON; TTML in `data.lyrics`. Smallest catalogue (~3.4k entries) but the only one with published API docs and an OpenAPI schema. |

- Usage: tried in the order above, first non-empty result wins; they are only reached when Apple's own endpoint yields nothing (no token, expired token, or that track has no lyrics in the user's catalogue). The user can switch all three off in `设置 › 播放页 › Apple Music 歌词 › 使用第三方歌词中转` (`AppleLyricsConfig` / the `third_party_lyrics` preference); with it off, only Apple's own endpoint is tried and unauthenticated users get no lyrics.
- What leaves the device: the Apple Music song ID of the track currently being played, sent to whichever of the three services is tried. No username, cookie, media-user-token, playback URL or file content is sent.
- Apple's own `/v1/me/account?meta=subscription` is used to populate the account card (`AccountInfo.detail` = subscription state). Apple exposes neither an Apple ID display name nor an avatar to web clients, so the avatar stays empty and the card shows the provider icon. The same response's `meta.subscription.storefront` is cached and used as the default catalogue, so a non-US account is no longer forced onto the US storefront.
- Attribution: this relay approach, and the endpoint contracts above, follow the same pattern used by [Mornye](https://github.com/mornyeapp/Mornye) (`rust_backend/crates/providers/src/lyrics/builtin/apple.rs`) and [musicdl](https://github.com/CharlesPikachu/musicdl). No upstream source code is bundled in this repository.
- Stability: these are volunteer-run public services with no SLA and may rate-limit or disappear; the app treats any failure as "no lyrics for this track" rather than surfacing an error.

### Apple Music full-track playback (Widevine)

A song resource requested with `extend=extendedAssetUrls` carries an `extendedAssetUrls.enhancedHls` URL — a full-length HLS master manifest (measured: the complete track duration, with ALAC, Dolby Atmos, AAC 256k, AAC-HE 64k and binaural/downmix variants), available with only the anonymous developer token. The `.m4p` direct links in the same object are FairPlay-protected (`moov` contains `sinf` + `frma`), and every variant of the master manifest is triple-DRM `SAMPLE-AES`: `com.apple.streamingkeydelivery` (FairPlay, `skd://itunes.apple.com/…`), `com.microsoft.playready` and Widevine. There is no unencrypted path — `previews` is the only clear content, and it is 30–90 seconds.

Android can only satisfy Widevine of the three (FairPlay's Streaming SDK is licensed by Apple to approved partners only and has no public implementation; PlayReady's MediaDrm plugin is essentially absent from phones). The app therefore hands DRM to the device's own Widevine CDM through Media3: `DefaultDrmSessionManager` + a `MediaDrmCallback` (`playback/AppleWidevineDrm.kt`) that wraps the CDM's challenge in Apple's JSON envelope and POSTs it to `https://play.itunes.apple.com/WebObjects/MZPlay.woa/wa/acquireWebPlaybackLicense`, decoding the base64 `license` field from the response. The `DrmConfiguration.licenseUri` carries `adamId` and the PSSH as query parameters because the callback needs them and `ExoMediaDrm.KeyRequest` does not expose them. The default developer token and the pasted Cookie's `media-user-token` are sent exactly as they are for `amp-api` requests — a missing or expired token makes Apple answer `failureType: 2002` ("Your session has ended"), which surfaces as a playback error and falls back to the preview. No Widevine device private key (`.wvd`) or equivalent is used, bundled or required; decryption happens inside the platform CDM.

Two details worth keeping if this is ever revisited:

- The media playlist carries **two** Widevine `#EXT-X-KEY` entries. The first, before `#EXT-X-MAP`, is the init-segment default and must be skipped — `data/native/AppleHlsManifest.kt` hardcodes it. That constant is a two-line string literal in the upstream source and is easy to transcribe one `A` short, which silently breaks the skip while leaving tests green when the fixture copies the same wrong value; `AppleHlsManifestTest` therefore pins its length and base64 validity.
- Only AAC tiers are selected (`audio-stereo-256` first, then 128k and HE 64k). ALAC would need the FairPlay wrapper, and Atmos (`ec-3`) decoders are not universal.

Attribution: the license-exchange envelope, the `data:text/plain;base64,<PSSH>` URI form passed as `uri`, and the default-key skip follow [gamdl](https://github.com/glomatico/gamdl) (`gamdl/api/apple_music.py`, `gamdl/interface/song.py`, `gamdl/interface/constants.py`). No upstream source code is bundled in this repository; only the endpoint contracts and the ordering of the flow were reused.

- Not verified on device: whether Apple's Widevine licence server accepts a generic Android device's CDM, and whether the resulting stream decrypts, could not be tested here. What *was* verified with a real signed-in account (2026-11-05): `/v1/me/account?meta=subscription` returns `active: true`; `/v1/play/assets?id=<adamId>&kind=song&includeLicenseUrls=true&hlsEncryption=CBC&hlsProfile=enhancedHls` returns `keyServerUrl` (matching the constant above), a `widevineKeyCertificateUrl` and a `url` pointing at a `…_lossy.m3u8` manifest that is structurally identical to the `enhancedHls` one; and the licence endpoint accepts the session — without a token it answers `failureType: 2002` ("Your session has ended"), with a valid token and a deliberately malformed challenge it answers `errorCode: -42585` / `status: -1021` instead, i.e. it gets past authentication and fails only on the challenge. The final step cannot be exercised here because the x86 emulator cannot instantiate a Widevine CDM at all (`MediaDrm` throws `UnsupportedSchemeException: NO_INIT`), so a physical device is required. The failure mode remains a playback error that falls back to the preview, i.e. no worse than before this was added.

## YesPlayMusic (lyrics background rhythm)

- Upstream: https://github.com/ijoji42/YesPlayMusic
- Reference revision: 347cf629a07340bae33a09ed0ae9ee502be27c1a
- License: MIT License
- Usage: the per-band automatic gain control, spectral-flux onset detection, refractory window and beat envelope in `playback/RhythmAnalysis.kt`, and the reactive lyrics backdrop design in `ui/player/LyricsBackdrop.kt`, are adapted from `src/utils/audioAnalyser.js` and `src/views/lyrics.vue`. The Android implementation taps ExoPlayer PCM instead of Web Audio. No upstream binaries, images or other assets are bundled.

```
MIT License

Copyright (c) 2020-2023 qier222

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## folia-major (poster wall)

- Upstream: https://github.com/chthollyphile/folia-major
- Revision checked: f96c65b27f7ca351e8db781301cedfa0a52252e2 (upstream HEAD on 2026-10-29)
- License: GNU Affero General Public License v3.0
- Location: `app/src/main/java/com/github/mytv/music/ui/poster` (the `Wall*.kt` layout core and the poster UI built on it)
- Usage: the queue / collection poster wall adapts the layout mechanism of folia-major's Lattice view: 12×8-unit blocks holding 12 poster slots; four hand-drawn block templates × four mirrors, with the template chosen by a linear step over the block coordinates and the mirror by a coordinate hash; infinite tiling of a repeat cell of ceil(N/12) blocks; growing a tapped poster in place to 6×6 and reflowing only its own block with the minimum-movement exact cover; following the current track with the camera to the nearest copy; and D-pad navigation scored as gap + 2·miss + pitch. myMusic redrew the four templates, precomputes the 192 reflows offline (`WallReflowTable.kt`) and replaces the visual layer with Material 3 Expressive components. The code is a Kotlin rewrite, not a copy of the upstream TypeScript, and no upstream assets are bundled. It is a derivative work distributed under AGPL-3.0; modifications must retain this notice and the AGPL-3.0 terms.

## Folia mods (full-screen lyric animations)

Location: `app/src/main/java/com/github/mytv/music/ui/player/stage` (`modes/` holds one file per ported animation). Each mod was read from the package in the Folium mod catalog and rewritten as native Kotlin / Jetpack Compose drawing code: no upstream JavaScript, WebView, script engine or dynamic code loading is involved, and no upstream images, fonts or other assets are bundled. Visual parameters that were not exposed in the app keep the upstream defaults. Random motion is seeded per song instead of `Math.random`, and every port draws a static frame when "reduce motion" is on.

### folia-major official sample mods (AGPL-3.0)

- Upstream: https://github.com/chthollyphile/folia-major (catalog `mods/official/sample-aurora-visualizer` 1.0.1 and `mods/official/visualizer52hz` 1.0.1, author "Folia Mod Samples")
- License: GNU Affero General Public License v3.0
- Usage: the "虹光" (aurora) and "52Hz" lyric animations port the drawing logic of these two samples (the aurora ribbons and per-character glow; the 52Hz concentric rings, character timing and beat response, with beats taken from myMusic's own rhythm analysis). The mod interface itself (settings schema with merge-defaults and clamping, the per-frame stage context, character timings and the line index that is −1 between lines) follows the Folium v1.x documentation in the same repository. These files are derivative works distributed under AGPL-3.0; modifications must retain this notice and the AGPL-3.0 terms.

### tumuyan's community mods (AGPL-3.0)

- Upstream: https://cnb.cool/ai-zoomer/fork-from/folia, the source repository the Folium mod catalog lists for both packages (catalog `mods/community/cinerama` 1.0.0 @ 2498536c457f316abf1219decbb82b80faaef2b6 and `mods/community/visualizer-jump` 1.2.0 @ f77181ca827f1a65c8a7c2ae5298fd1c8a44fe92, author tumuyan)
- License: GNU Affero General Public License v3.0 (the license of that repository; the mod packages carry no separate license file)
- Usage: the "巨幕" (cinerama) and "跳一跳" (visualizer-jump) lyric animations port the drawing logic of these mods (cinerama's per-line layouts and marquee bands; visualizer-jump's isometric pillars, jumping runner and translation placement). Settings not shown in the app keep the upstream defaults; visualizer-jump's own translation picker is replaced by the app-wide "歌词下面那一行" setting. These files are derivative works distributed under AGPL-3.0; modifications must retain this notice and the AGPL-3.0 terms.

### Community mods (MIT)

| Animation in myMusic | Mod | Copyright holder | Source |
| --- | --- | --- | --- |
| MiSide 掉落 | miside-drop 2.5.3 | baiyangmuzz | https://github.com/baiyangmuzz/miside-drop @ a9d5b1b5b52527e26fa1a8ef1be2e7b08fd3bda8 |
| 动感波光 | wave-light 1.6.0 | pomepii | https://github.com/Zhangyx0824/folia-mod-wave-light @ eb950c3530694533ff63acfc9d17565d2a11a858 |
| 黑胶唱片 | vinyl-disc 1.8.0 | pomepii | https://github.com/Zhangyx0824/folia-mod-vinyl-disc @ 8c8a3acc4ee5d21b84bc646e60ec48f59c40922c |
| 星潮·银河 | stardrift 1.39.0 | w0w1w2 | https://github.com/w0w1w2/stardrift @ c931c6ec94dadcca8265ef0d816de884bf57c8f6 |

"按速度" (switching animations by tempo) takes its idea — measure the song's BPM, then map tempo bands to animations — from bpm-style-director 1.0.0 (Copyright (c) 2026 LingShiQwQ, https://github.com/LingShiQwQ/folia-bpm-style-director @ 0620874b93087ccfb8e96392b6796c4620e119bc, MIT). No code was taken; the BPM comes from myMusic's existing beat tracker.

Each of the mods above ships the following license, with its own copyright line (Copyright (c) 2026 baiyangmuzz; Copyright (c) 2026 pomepii; Copyright (c) 2026 w0w1w2; Copyright (c) 2026 LingShiQwQ):

```
MIT License

Copyright (c) 2026 <copyright holder listed above>

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### Independent reimplementations

These features were written from the mods' public descriptions only; none of their code is used.

- Spectrum overlay — spectrum-visualizer 0.4.0 (ACUNGER0321, https://github.com/ACUNGER0321/-spectrum-visualizer-folia-mods-): 48 bands, loudness and peak frequency, fed by myMusic's own PCM analysis.
- Splitting one-line bilingual lyrics — lyric-split-translation 1.2.0 (tumuyan, https://cnb.cool/ai-zoomer/fork-from/folia): the whole-song divider vote and threshold rule described in its README.
- Per-song random animation — lyric-style-switcher 1.2.1 (Huaq520, https://github.com/Huaq520/lyric-style-switcher).
- Simplified-to-Traditional conversion and romanization use the transliterators built into Android (`android.icu.text.Transliterator`, Android 10+); no dictionary or library is bundled. opencc-traditional-lyrics and bilingual-ruby-lyrics were consulted only for the feature set.

### Folia "Latent" host background (AGPL-3.0)

- Upstream: https://github.com/chthollyphile/folia-major, revision a82d000d077e4731427bff895db5dc6b3c3c8c7b (2026-11-28)
- License: GNU Affero General Public License v3.0
- Location: `app/src/main/java/com/github/mytv/music/ui/player/stage/LatentBackground.kt`
- Usage: under the seven Folia-derived lyric animations above, the player paints Folia's default host background "Latent" instead of myMusic's own flow backdrop, ported from `src/components/visualizer/backgrounds/latent/` (`LatentBackground.tsx`, `tuning.ts`, `entry.tsx`), `backgrounds/useBlendedColors.ts`, `src/utils/colorPalette.ts` (`extractRepresentativeColorsFromPixels`), `src/utils/colorExtractor.ts`, `src/utils/colorMix.ts`, the Midnight theme in `src/services/baseThemes.ts`, the defaults in `src/types.ts` and the colour blend timing in `styleTransition/softFocus.ts`. Both shader layers are evaluated on the CPU (the mesh on a coarse grid, the dither pattern per cell); the audio response maps myMusic's three bands onto Folia's five. This file is a derivative work distributed under AGPL-3.0; modifications must retain this notice and the AGPL-3.0 terms.

### Folia "Common" host background (AGPL-3.0)

- Upstream: https://github.com/chthollyphile/folia-major, revision a82d000d077e4731427bff895db5dc6b3c3c8c7b (2026-11-28)
- License: GNU Affero General Public License v3.0
- Location: `app/src/main/java/com/github/mytv/music/ui/player/stage/StageBackdrops.kt`
- Usage: the Folia lyric animations' host background option "封面渐变" and "几何" are ported from `src/components/visualizer/backgrounds/common/` (`entry.tsx`, `FluidBackground.tsx`, `GeometricBackground.tsx`, `GeometricBackground.css`): the cover-colour layer (blurred cover, diagonal primary/secondary gradient at 40% overlay, theme colour at 0.75) and the geometric layer (15 drifting/rotating shapes, 20 rising particles, vignette, per-band scale from myMusic's three bands). The blurred cover reuses myMusic's cached software-blurred cover sheet. This file is a derivative work distributed under AGPL-3.0; modifications must retain this notice and the AGPL-3.0 terms.

### Folia "Nomand" host background (AGPL-3.0)

- Upstream: https://github.com/chthollyphile/folia-major, revision a82d000d077e4731427bff895db5dc6b3c3c8c7b (2026-11-28)
- License: GNU Affero General Public License v3.0
- Location: `app/src/main/java/com/github/mytv/music/ui/player/stage/NomandBackground.kt`
- Usage: the Folia lyric animations' host background option "漫游" is ported from `src/components/visualizer/backgrounds/nomand/` (`NomandBackgroundLayer.tsx`, `nomandShaderAdjustments.ts`, `tuning.ts`, `entry.tsx`): its five Paper image effects (image dithering, fluted glass, paper texture, halftone dots, lens distortion) and their tuning, with the shape parameters from `nomandShaderAdjustments.ts` and the defaults from Folia's `DEFAULT_NOMAND_BACKGROUND_TUNING`. The shaders are Paper Shaders' `imageDitheringFragmentShader`, `flutedGlassFragmentShader`, `paperTextureFragmentShader`, `halftoneDotsFragmentShader`, `lensDistortionFragmentShader` plus `shader-utils.js` and `shader-sizing.js`, evaluated on the CPU (`NomandBackground.kt`, `NomandEffects.kt`). The 128×128 noise texture at `app/src/main/assets/nomand/noise.png` is Paper Shaders' `getShaderNoiseTexture()` image. These files are derivative works distributed under AGPL-3.0; modifications must retain this notice and the AGPL-3.0 terms.

### Paper Shaders (Apache-2.0)

- Upstream: https://github.com/paper-design/shaders (`@paper-design/shaders` 0.0.80, with the `@paper-design/shaders-react` 0.0.80 defaults Folia relies on)
- License: Apache License 2.0
- Usage: `LatentBackground.kt` reimplements in Kotlin the `meshGradient` and `dithering` fragment shaders (with the shared vertex shader's sizing and fit logic) that Latent draws with; `NomandBackground.kt` and `NomandEffects.kt` reimplement `imageDitheringFragmentShader`, `flutedGlassFragmentShader`, `paperTextureFragmentShader`, `halftoneDotsFragmentShader`, `lensDistortionFragmentShader`, `shader-utils.js` and the cover-fit part of `shader-sizing.js`, and bundle Paper Shaders' noise texture (`assets/nomand/noise.png`). No Paper Shaders shader code is bundled. The upstream NOTICE reads:

  > Paper Shaders
  > Copyright 2026 Paper
  >
  > Powered by Paper Shaders:
  > https://shaders.paper.design

## Rush (full-screen lyric animation "Rush" and lyric share cards)

- Upstream: https://github.com/shub39/Rush
- Revision checked: 546e72fd3c2afe1fdaf6a934cc8a9471dc839cb4 (release 7.5.3, 2026-11-27) for the lyric animation; first ported from 9fa1391c4b4b472f7d03c9bfbd47612330574463 (master on 2026-11-09, app version 7.2.1)
- Metadata fallback: the LRCLIB search sequence (cleaned title/artist/album, combined query, then original title) follows the 7.2.1 revision's `LrcLibApi`. Lyrics come from the public LRCLIB service. Rush uses Genius search artwork; myMusic instead uses tokenless Apple Search results so no upstream credential is bundled. Matching and candidate scoring use myMusic's existing `TrackMatcher`. Implementation: `app/src/main/java/com/github/mytv/music/data/metadata/CommunityMetadata.kt`.
- Share cards revision checked: 5a952bf6894df97b63819bdb372abad479c503f6 (master on 2026-11-18)
- Copyright (C) 2026 Shubham Gorai
- License: GNU General Public License v3.0 or (at your option) any later version
- Location: `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/Rush*.kt`,
  `app/src/main/java/com/github/mytv/music/ui/player/share/{ShareCards,ShareCardShapes,ShareLyricsScreen,ShareModel}.kt`
- Usage: the "Rush" lyric animation is a Kotlin rewrite of Rush's lyrics page:
  the synced lyric list (current line anchored at one third of the viewport,
  0.8 scale and distance blur for other lines, auto-scroll pause after dragging),
  the per-word feathered highlight with optional duration-based font weight,
  the three-dot interlude indicator, the gradient blur over the top and bottom
  10% of the lyric list (6 dp at the edge falling to 0), the landscape cover
  column (30% of the screen width, cover at 80% of the column, title and artist
  below; myMusic's player lays it out next to its own controls), and the six lyric
  backgrounds (solid, blurred album art, the "hypnotic" 3×3 animated mesh
  gradient with its 12-colour palette, the "curve" AGSL shader, the wave and
  gradient visualizers). Audio input comes from myMusic's own PCM analysis
  instead of android.media.audiofx.Visualizer. Rush draws the mesh with Compose's
  `MeshGradientPainter` on Android 14+ and the edge blur with `BlurRadiusSpec`;
  myMusic evaluates the same mesh on the CPU on every Android version, following
  the Bezier-patch and Oklab Catmull-Rom colour interpolation of AndroidX
  Compose's `MeshGradientConfig` / `BaseMeshGradientRenderer` (Apache License
  2.0), and approximates the edge blur with stepped blur layers on Android 12+.
  Since 2026-12-01 the blurred album art follows Rush's `ArtFromUrl` with
  `Modifier.blur(80.dp)` (image requested at the displayed size); below
  Android 12, where Rush does not offer this background, the same blur is
  applied in software. Its loading placeholder redraws the "Resonate" shimmer
  of Landscapist (https://github.com/skydoves/landscapist, Apache License 2.0)
  that `ArtFromUrl` uses; no Landscapist code is bundled.
  No fonts, icons, strings or other assets from Rush are bundled.
- Usage (lyric share cards): the nine share card layouts (Spotify, Rushed,
  Vertical, Couplet, Album Art, Hypnotic, Quote, Messy, Brat) with their pixel
  sizes on a 720 px wide card, the mapping of the 21 album art shapes to
  Material shapes, the card corner / color options and the full-screen 9:16
  (1080×1920) canvas, the "randomize" action and the Messy card's per-word
  random parameters, the ScaledToFit preview layout and the order of the share
  page options. Since 7.5.3 the Hypnotic card's background is the frozen frame
  of the same mesh gradient (phase 0.17). Some of these styles require Rush
  Pro; myMusic offers all of them for free. No fonts, icons, strings or other
  assets from Rush are bundled.
- These files keep the upstream GPL-3.0-or-later header and copyright line and
  carry a notice of the changes made and the date. They are combined with the
  AGPL-3.0 code of myMusic under section 13 of both licenses; the combined
  work is distributed under AGPL-3.0, and the Rush-derived files remain
  available under GPL-3.0-or-later.

## AMLL (full-screen lyric animation "AMLL")

- Upstream: https://github.com/amll-dev/applemusic-like-lyrics (`packages/core`, version 0.7.2)
- Revision checked: 4d8e0270e95c49cb061599de9d08ecf93c0147eb (2026-11-28)
- Copyright (C) the AMLL contributors (amll-dev)
- License: GNU Affero General Public License v3.0
- Location: `app/src/main/java/com/github/mytv/music/ui/player/stage/modes/Amll*.kt`
- Usage: the "AMLL" lyric animation is a Kotlin / Jetpack Compose rewrite of
  AMLL's lyric player and mesh background: line grouping with background
  vocals and duet sides, the timeline that decides which lines are playing and
  highlighted, the layout (interlude gap, staggered per-line delays, depth blur
  levels), the word-by-word mask sweep and float, the emphasis of long notes,
  the three-dot interlude indicator, the cover processing (contrast,
  saturation, brightness, box blur), the control-point presets and generator
  and the bicubic Hermite mesh. Options
  the app does not expose keep the upstream defaults. Bezier easings use
  Compose's own `CubicBezierEasing`; the mesh is drawn with
  `Canvas.drawBitmapMesh` instead of WebGL, with per-vertex colors sampled on
  the CPU. No upstream JavaScript, fonts, images or other assets are bundled;
  shaders are rewritten in Kotlin or AGSL (see "Backgrounds" below).
- Changed on 2026-11-28 to follow measurements of Apple Music (frame-by-frame
  fits of an iOS 16.2 screen recording, plus constants from the Android app and
  the web player): the per-line springs and their solver were replaced by a
  430 ms cubic-bezier(0.25, 0.1, 0.25, 1) glide, lines change 500 ms before
  they are sung, the focus line's top edge sits at 24.6 % of the stage height,
  and several sizes, opacities and timings were adjusted (see the change notes
  at the top of each `Amll*.kt` file). The upstream spring solver, which was
  marked "MIT License github.com/pushkine/", is no longer included.
- Changed on 2026-12-14 to follow a frame-by-frame fit of an Apple Music
  (Android) screen recording: the long-note emphasis glow is a fixed white
  glow (65 % peak, shadow radius 0.11 em) instead of growing with the note
  length, the emphasis strength has a floor of 0.8, and a line's last word
  also counts the pause before the next line when deciding whether to
  emphasise it.
- Backgrounds (2026-12-01): the background choices follow the renderers that
  AMLL's player (`packages/react-full`, `BACKGROUND_RENDERERS` and the
  `#111111` `css-bg` colour) offers. Besides the mesh, myMusic ports
  `PixiRenderer` (`AmllPixi.kt`), `IsolationRenderer` (`AmllIsolation.kt`),
  `TitaniumRenderer` (`AmllTitanium.kt`) and the palette module they share
  (`AmllPalette.kt`). The Pixi renderer's filter chain reproduces on the CPU
  the arithmetic of Pixi 7.4.3's `BlurFilter` and `ColorMatrixFilter` and of
  pixi-filters 5.1.1's `BulgePinchFilter` (https://github.com/pixijs, MIT
  License); no Pixi code is bundled. Isolation is evaluated on the CPU;
  Titanium's fragment shader is translated to AGSL and only offered on
  Android 13 and later.
- Isolation's shader is AMLL's WebGL 1 port of the IsolationEffect in
  Storyteller-Studios/Cirrus (https://github.com/Storyteller-Studios/Cirrus,
  Apache License 2.0, `src/Cirrus/Resources/Isolation.cs`), which itself was
  ported from Storyteller-Studios/Isolation
  (https://github.com/Storyteller-Studios/Isolation, MIT License).
- The palette module is AMLL's port of Storyteller-Studios/Impressionist
  (https://github.com/Storyteller-Studios/Impressionist, MIT License,
  Copyright (c) 2024 Storyteller Studios and contributors), whose K-Means
  palette comes from wieslawsoltes/PaletteGenerator (MIT License) and whose
  octree quantizer comes from bacowan/cSharpColourQuantization (The
  Unlicense).
- These files keep the upstream AGPL-3.0 notice and carry a notice of the
  changes made and the date. Modifications must retain this notice and the
  AGPL-3.0 terms.

## MaterialKolor

- Upstream: https://github.com/jordond/MaterialKolor
- Version: 6.0.0
- License: MIT License
- Usage: dynamic color schemes generated from the album cover (`ui/theme`).

## Haze

- Upstream: https://github.com/chrisbanes/haze
- Version: 2.0.1
- License: Apache License 2.0
- Usage: blur behind the mini player, navigation bar and bottom player bar.

## Lyricon / 词幕

- Upstream: https://github.com/tomakino/lyricon
- Version: Provider / Subscriber SDK 0.1.70
- License: Apache License 2.0
- Usage: the Provider SDK publishes myMusic's current song, timed and word-by-word lyrics, translation and playback position to Lyricon; the Subscriber SDK receives the active player's corresponding state. Integration follows the official documentation at https://tomakino.github.io/lyricon/zh-cn/developer/provider/ and https://tomakino.github.io/lyricon/zh-cn/developer/subscriber/.
- Distribution: the SDK AARs and their lyric model dependency are resolved from Maven Central and packaged by Gradle. No upstream source files, images or other assets are vendored in this repository. The Android 6.0–8.0 no-op behaviour is provided by the SDK; the Binder / SharedMemory bridge requires Android 8.1 or later.

## SuperLyric / SuperLyricApi

- Upstream: https://github.com/HChenX/SuperLyric and https://github.com/HChenX/SuperLyricApi
- Version: SuperLyricApi 4.0
- License: GNU Lesser General Public License v2.1 or later (LGPL-2.1-or-later in the source headers; the repository metadata lists LGPL-2.1), https://www.gnu.org/licenses/old-licenses/lgpl-2.1.txt
- Usage: the official Publisher API sends myMusic's current song, full timed and word-by-word lyrics, translation and phonetic text to the locally installed SuperLyric service. Playback state and progress are read from the system MediaSession by SuperLyric.
- Distribution: the AAR is resolved from JitPack and packaged by Gradle. No upstream source files, images or other assets are vendored in this repository. The AAR declares `minSdk 26`; myMusic keeps `minSdk 23`, allows the library only during manifest merge, and does not load the publisher on Android 6.0–7.x.

## Media3 FLAC decoder extension

- Upstream: https://github.com/androidx/media (`libraries/decoder_flac`, tag 1.11.1)
- License: Apache License 2.0
- Location: `lib-decoder-flac/src/main/java/androidx/media3/decoder/flac`, `lib-decoder-flac/src/main/jni`
- Usage: bundled Java/JNI sources of `LibflacAudioRenderer`; `DefaultRenderersFactory` loads the renderer reflectively so FLAC bypasses the device's own decoders.

## libFLAC

- Upstream: https://github.com/xiph/flac
- Version: 1.4.3
- License: Xiph BSD 3-Clause (`COPYING.Xiph` in the vendored tree). Headers under `src/share/` used by libFLAC are LGPL-2.1 (`COPYING.LGPL`); the full license texts are shipped alongside the source.
- Location: `lib-decoder-flac/src/main/jni/libflac`
- Usage: software FLAC decoder behind the Media3 extension above. Local changes: encoder sources are excluded from the CMake target (decoder only), and `_FILE_OFFSET_BITS=32` is defined because minSdk 23's 32-bit bionic only declares `fseeko64` from API 24.

## ONNX Runtime

- Upstream: https://github.com/microsoft/onnxruntime (Android package `com.microsoft.onnxruntime:onnxruntime-android` 1.22.0)
- License: MIT License
- Location: `lib-separation/src/main/jni/include/onnxruntime_c_api.h` (header taken from the AAR); the runtime library itself is not bundled.
- Usage: K 歌「本机分离」. When the user downloads the component, the app fetches only `jni/<abi>/libonnxruntime.so` from the published AAR and loads it at runtime through `lib-separation`'s JNI bridge (`OrtGetApiBase`).

## Ultimate Vocal Remover (UVR) MDX-Net models and processing

- Models: `UVR_MDXNET_9482.onnx` (K 歌「分离模型 · 标准」) and `UVR-MDX-NET-Inst_HQ_4.onnx` (「高质量」), trained by Ultimate Vocal Remover and its developers (Anjok07, aufr33) on KUIELab's MDX-Net (https://github.com/kuielab/mdx-net, MIT License). The files are UVR's originals from https://github.com/TRvlvr/model_repo/releases/tag/all_public_uvr_models, also fetched from the byte-identical copy at https://huggingface.co/nomadkaraoke/public_uvr_models (size and SHA-256 are checked). Downloaded only when the user taps download; not bundled.
- Model license: no license file ships with the model files. The UVR v5.6 README (License section) says: "For all third-party application developers who wish to use our models, please honor the MIT license by providing credit to UVR and its developers." UVR 6's Download Center catalog (`uvr6/data/model_catalog.json`, 2026-12-16) records no license for these two models. We use them under MIT as the UVR authors ask and credit UVR here; beyond that statement the license is unverified.
- Upstream code: https://github.com/Anjok07/ultimatevocalremovergui (v5.6 `separate.py` `SeperateMDX.demix` / `run_model`, `lib_v5/tfc_tdf_v3.py` `STFT`; MIT License) and https://github.com/nomadkaraoke/python-audio-separator (`audio_separator/separator/architectures/mdx_separator.py`; MIT License). Model parameters (n_fft, dim_f, dim_t, compensate, primary stem) are taken from UVR's `model_data_new.json` (https://github.com/TRvlvr/application_data), looked up by the md5 of each file's last 10,240,000 bytes.
- Location: `app/src/main/java/com/github/mytv/music/playback/karaoke/MdxDsp.kt`, `SeparationEngine.kt`
- Usage: `MdxDsp` re-implements UVR's chunked inference: hop 1024, 256-frame segments overlapped by 25 % and blended with `np.hanning` weights, `torch.stft`/`torch.istft` (center, reflect padding, periodic Hann) semantics, the lowest 3 bins zeroed, `[1, 4, dim_f, 256]` tensors, primary × compensate and the other stem = mix − primary. Local changes: segments are streamed instead of expanding the whole song, and the FFT is our own mixed-radix implementation.

## Center Cut (formula only)

- `app/src/main/java/com/github/mytv/music/playback/karaoke/CenterExtractor.kt` uses the per-bin soft mask α = 0.5 − 0.5·√(|L−R|² / |L+R|²) described by the Center Cut algorithm. Center Cut's implementations are GPL-2.0; only the published formula was used, no code was taken.

## Music platform brand marks

The platform icons in `app/src/main/res/drawable/ic_provider_*.xml` are **monochrome vector adaptations of the platforms' real brand marks**. Their outlines are traced from the official application artwork previously sourced through Apple's public App Store Search API, with Jamendo's mark taken from the official Jamendo website icon (all retrieved 2026-11-05). The geometry is normalized to a shared 24 × 24 canvas, but the characteristic shapes, negative spaces and proportions are preserved rather than redesigned. QQ Music uses only its actual green-note silhouette (not the yellow app-icon backdrop), and Bilibili uses only the `bilibili` wordmark (not the temporary event caption).

`ui/components/ProviderIcon.kt` supplies a shared rounded container and tints each mark with Material theme roles, so the icons follow light/dark themes and dynamic color instead of carrying unrelated brand backgrounds.

The set includes NetEase Cloud Music, QQ Music, Kugou Music, Kuwo Music, Migu Music, Apple Music, Soda Music / 汽水音乐, Bilibili, JOOX, 5sing, Qianqian Music and Jamendo. The local-files mark is adapted from Google's Material Icons `library_music` (Apache License 2.0).

The platform names and referenced brand identities remain trademarks of their respective owners (网易云音乐 / QQ音乐 / 酷狗音乐 / 酷我音乐 / 咪咕音乐 / Apple Music / 汽水音乐 / 哔哩哔哩 / JOOX / 5sing / 千千音乐 / Jamendo) and are used solely to identify the corresponding services. myMusic is not affiliated with, endorsed by, or sponsored by any of these companies. SodaM is a separate project: its logo (`drawable-*/ic_sodam_logo.png`) is covered above.

Where a platform cannot be identified — for example a provider id or name added upstream after this file was written — `ProviderIcon` falls back to a matching tonal badge with the platform's short name, so no platform ever renders as a blank space.

## NanoHTTPD

- Upstream: https://github.com/NanoHttpd/nanohttpd
- Version: 2.3.1
- License: BSD 3-Clause License
- Usage: temporary loopback / LAN HTTP server for the TV Gist / Gitee setup panel (`data/sync/SyncSetupServer.kt`). The server runs only while that page is open in the foreground. All HTML, CSS and JavaScript are bundled locally; no NanoHTTPD example application or external web assets are included.

```
Copyright (c) 2012 - 2016, nanohttpd

Redistribution and use in source and binary forms, with or without modification,
are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.

2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

3. Neither the name of the nanohttpd nor the names of its contributors
   may be used to endorse or promote products derived from this software without
   specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF
LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE
OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED
OF THE POSSIBILITY OF SUCH DAMAGE.
```

## Nayuki QR Code generator

- Upstream: https://github.com/nayuki/QR-Code-generator
- License: MIT License
- Location: `app/src/main/java/com/github/mytv/music/ui/settings/QrCode.kt` (`QrEncoder`, `QrCodeImage`)
- Usage: reference implementation for the local QR encoder (byte mode, error-correction level M, versions 1–40, Reed–Solomon ECC, mask selection). The Kotlin port is a derivative work distributed under AGPL-3.0. It renders the login QR codes, the project / Telegram QR codes on the About screen, and the temporary TV sync-setup address, so no QR image has to be fetched from a third-party service.

## Roboto Flex

- Upstream: https://github.com/googlefonts/roboto-flex (via https://github.com/google/fonts/tree/main/ofl/robotoflex)
- License: SIL Open Font License, Version 1.1
- Location: `app/src/main/res/font/roboto_flex.ttf`
- Modifications: subset to Latin, Latin-1, general punctuation and currency symbols; all variation axes except `wght`, `wdth` and `slnt` are pinned to their defaults (fontTools `subset` + `varLib.instancer`). The Android TV launcher banner (`res/drawable/tv_banner.xml`) embeds `myMusic` glyph outlines converted to vector paths from the same subset.

```
Copyright 2017 The Roboto Flex Project Authors (https://github.com/TypeNetwork/Roboto-Flex)

This Font Software is licensed under the SIL Open Font License, Version 1.1.
This license is copied below, and is also available with a FAQ at:
http://scripts.sil.org/OFL


-----------------------------------------------------------
SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007
-----------------------------------------------------------

PREAMBLE
The goals of the Open Font License (OFL) are to stimulate worldwide
development of collaborative font projects, to support the font creation
efforts of academic and linguistic communities, and to provide a free and
open framework in which fonts may be shared and improved in partnership
with others.

The OFL allows the licensed fonts to be used, studied, modified and
redistributed freely as long as they are not sold by themselves. The
fonts, including any derivative works, can be bundled, embedded, 
redistributed and/or sold with any software provided that any reserved
names are not used by derivative works. The fonts and derivatives,
however, cannot be released under any other type of license. The
requirement for fonts to remain under this license does not apply
to any document created using the fonts or their derivatives.

DEFINITIONS
"Font Software" refers to the set of files released by the Copyright
Holder(s) under this license and clearly marked as such. This may
include source files, build scripts and documentation.

"Reserved Font Name" refers to any names specified as such after the
copyright statement(s).

"Original Version" refers to the collection of Font Software components as
distributed by the Copyright Holder(s).

"Modified Version" refers to any derivative made by adding to, deleting,
or substituting -- in part or in whole -- any of the components of the
Original Version, by changing formats or by porting the Font Software to a
new environment.

"Author" refers to any designer, engineer, programmer, technical
writer or other person who contributed to the Font Software.

PERMISSION & CONDITIONS
Permission is hereby granted, free of charge, to any person obtaining
a copy of the Font Software, to use, study, copy, merge, embed, modify,
redistribute, and sell modified and unmodified copies of the Font
Software, subject to the following conditions:

1) Neither the Font Software nor any of its individual components,
in Original or Modified Versions, may be sold by itself.

2) Original or Modified Versions of the Font Software may be bundled,
redistributed and/or sold with any software, provided that each copy
contains the above copyright notice and this license. These can be
included either as stand-alone text files, human-readable headers or
in the appropriate machine-readable metadata fields within text or
binary files as long as those fields can be easily viewed by the user.

3) No Modified Version of the Font Software may use the Reserved Font
Name(s) unless explicit written permission is granted by the corresponding
Copyright Holder. This restriction only applies to the primary font name as
presented to the users.

4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font
Software shall not be used to promote, endorse or advertise any
Modified Version, except to acknowledge the contribution(s) of the
Copyright Holder(s) and the Author(s) or with their explicit written
permission.

5) The Font Software, modified or unmodified, in part or in whole,
must be distributed entirely under this license, and must not be
distributed under any other license. The requirement for fonts to
remain under this license does not apply to any document created
using the Font Software.

TERMINATION
This license becomes null and void if any of the above conditions are
not met.

DISCLAIMER
THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT
OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT. IN NO EVENT SHALL THE
COPYRIGHT HOLDER BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
INCLUDING ANY GENERAL, SPECIAL, INDIRECT, INCIDENTAL, OR CONSEQUENTIAL
DAMAGES, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF THE USE OR INABILITY TO USE THE FONT SOFTWARE OR FROM
OTHER DEALINGS IN THE FONT SOFTWARE.
```
