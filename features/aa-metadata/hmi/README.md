# HMI metadata bridge – compile-only candidate

MediaView is an isolated Java presentation model, not an installed HMI component. DsiAdapter uses the original DSI TrackData/PlaybackInfo getter signatures. It does not subscribe to DSI, create sources, publish ASL lists, call MediaPlayer, or touch audio routing. The caller must serialize callbacks, assign an authorized session epoch, and supply actual display ownership; same-session event ordering must be handled by the OEM adapter. No cover, time or duration mapping until semantics/units confirmed. 4096 UTF-16 code units is a prototype bound.

Host test, Java 21 (classfile target 8, not J9):
```sh
out="$(mktemp -d)"
javac --release 8 -Xlint:all,-options -Werror -d "$out" MediaView.java MediaViewTest.java
java -cp "$out" research.aa.metadata.MediaViewTest
# Original private OEM dsiifc.jar SHA256 6a18114142295fe2bd7cf0b739f40e9ce082bbbaa272eb35e2bea02d4bf92341
javac --release 8 -Xlint:all,-options -Werror -cp "$out:/path/dsiifc.jar" -d "$out" DsiAdapter.java
```
Only newly written model code executed on host. Original OEM JAR used for compile-only type checking. For target J9 Foundation 1.1, separate classfile 46/ABI/verification work needed. No generated target classes or proprietary JAR committed. See [analysis](../../../docs/analysis/aa-media-hmi.md).
