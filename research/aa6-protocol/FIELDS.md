# AA 6.x field numbers for RC31-AA6 (as of 2026-12-01)
Sources: [P] = aa-proxy-rs src/protos/protos.proto (copy alongside, GPL-2, internal reference only).
[B] = open-android-auto via aasdk #32 (deep trace of the APK), [C/D] = aasdk issues #11/#14, [OH] = open-headunit PR #1220.
Wire types: all fields are proto2, varint unless noted.

## 1. UI config / insets
- MediaSinkService.video_configs = 4 (repeated VideoConfiguration). VideoConfiguration: 1 codec_resolution, 2 frame_rate, 3 width_margin, 4 height_margin, 5 density, 6 decoder_additional_depth, 7 viewing_distance, 8 pixel_aspect_ratio_e4, 9 real_density, 10 video_codec_type, **11 ui_config (msg)** [P].
- CAUTION, two schemas for field 11:
  - Legacy [P "UiConfig"]: 1 margins, 2 content_insets, 3 stable_content_insets (each Insets{1 top, 2 bottom, 3 left, 4 right}), 4 ui_theme.
  - Real wire schema according to the APK trace [P comment + B, "AdditionalVideoConfig"]: 1 min_resolution, 2 max_resolution, 3 preferred_resolution (each VideoResolutionRange{1 width, 2 height, 3 density, 4 fps}), 4 ui_theme, 5 hidden_ui_elements (repeated enum: 1 CLOCK, 2 BATTERY_LEVEL, 3 PHONE_SIGNAL, 4 NATIVE_UI_AFFORDANCE, 5 NAVIGATION_TURN_DATA_AVAILABLE), 6 resize_actions (repeated {1 action: 1 SMALLER, 2 LARGER}), 7 margin_configs (repeated {1 insets: VideoInsets{**1 left, 2 top, 3 right, 4 bottom**}}), 8 blended_ui_config [B].
  - Recommendation: use the AdditionalVideoConfig layout (aa-proxy-rs uses it for UpdateUiConfigRequest).
- UiTheme: 0 AUTOMATIC, 1 LIGHT, 2 DARK.
- Media channel IDs [P]: 0x8009 UpdateUiConfigRequest{1 config: AdditionalVideoConfig}, 0x800A UpdateUiConfigReply{1 ui_config}; 0x8011/0x8012 UpdateHuUiConfigRequest/Response [P/B]; payloads for 0x8011/12 are not known.
- [OH]: at 6.1 OH sends field 11 per VideoConfiguration (margins + clock/battery/signal); 1.2/1.6 use the old fields.
- Alternative without field 11: ServiceDiscoveryResponse 12 hide_projected_clock (bool), session_configuration 13 UI_CONFIG_HIDE_CLOCK [C/D].

## 2. Material You
- MediaSinkService **field 9** color_scheme_support (enum: 0 BASIC, 2 MATERIAL_YOU_V2, 3 MATERIAL_YOU_V3) [B]. It is only an enum flag; no colour message is known. Not in [P] (there MediaSinkService ends at 8 initial_content_keycode).

## 3. PointerAction
- [P]: 0 DOWN, 1 UP, 2 MOVED, 5 POINTER_DOWN, 6 POINTER_UP. **3 CANCEL, 4 OUTSIDE** come only from [C/D] (Android MotionEvent numbering), as a definition. How the phone reacts is not verified. TouchEvent: 1 pointer_data{1 x, 2 y, 3 pointer_id}, 2 action_index, 3 action; InputReport 3 touch_event, 0x8001 on the input channel.

## 4. Battery / ByeBye
- Control type 23 (0x17) BatteryStatusNotification {1 battery_level uint32 required, 2 time_remaining_s, 3 critical_battery bool} [P]. Direction is not documented. By name and the aasdk handling, it is **phone -> HU** (phone battery for the HU status bar). It gives the HU no "ignition off" function.
- ByeByeRequest {1 reason}: [P] 1 USER_SELECTION, 2 DEVICE_SWITCH, 3 NOT_SUPPORTED, 4 NOT_CURRENTLY_SUPPORTED, 5 PROBE_SUPPORTED; [B] adds 6 WIRELESS_PROJECTION_DISABLED, **7 POWER_DOWN**, 8 USER_PROFILE_SWITCH. Control 15 request / 16 response.

## 5. 48 kHz guidance
- [OH] PR #1220: at 1.6 and 6.1 the speech/guidance sink (AudioStreamType GUIDANCE) offers 48 kHz FIRST, then the old 16 kHz. Music and system are unchanged. AudioConfiguration {1 sampling_rate, 2 number_of_bits, 3 number_of_channels}, i.e. audio_configs (field 3) = [48000/16/1, 16000/16/1]. The exact channel count in OH was not seen; mono is assumed. The phone chooses via Setup/Config (0x8000/0x8003, config index).
- AudioStreamType from 4 upward is contradictory (aasdk TELEPHONY=4 vs OH ALARM=4, GUIDANCE=5 ...). In practice, use the stream type the VW lib already sends for its guidance sink.

## 6. Radio
- Service field 7 radio_service: RadioService{1 radio_properties repeated (1 radio_id, 2 type ...)}; [B] field 2 band groups (v2).
- v1 IDs [P]: 0x8001 ActiveRadioNotification, 0x8002 SelectActiveRadioRequest, 0x8003/4 StepChannel, 0x8005/6 SeekStation, 0x8007/8 ScanStations, 0x8009/A TuneToStation, 0x800B/C GetProgramList, 0x800D StationPresetsNotification, 0x800E/F CancelOperations, 0x8010/11 ConfigureChannelSpacing, 0x8012 RadioStationInfoNotification, 0x8013/14 MuteRadio, 0x8015/16 GetTrafficUpdate, 0x8017/18 RadioSource, 0x8019 RadioStateNotification.
- v2 [B, from AA 16.2, observed]: 0x801A ProgramListNotification (HU->phone), 0x801B ProgramInfoNotification (HU->phone, field 3 is_favorite), 0x801C/D Mute req/resp, 0x801E TuneRequest (phone->HU, kHz e.g. 92600) / 0x801F response, 0x8020 FavoriteListNotification (HU->phone), 0x8021 FavoriteToggleRequest, 0x8022 TuneDirectionRequest (seek), 0x8023 SearchRequest (action_id, scan_fm when the tab opens). Field layouts of v2 are only in oaa (not reachable here).
- In the captured session [B] the phone used v2; whether phones still use v1 is unknown. Our 1.3 lib has a RadioEndpoint (v1), but VW never registers radio_service, so it is untested on our device.
