# gofeed-android-0.2.7-memfree.aar

The feed parser, built from https://github.com/spacecowboy/gofeed-android at tag v0.2.7 (MIT)
with one change in `gofeed/export.go`: `ParseBodyBytes` calls `debug.FreeOSMemory()` after
parsing a body of 1 MiB or more. Without it the Go runtime keeps the heap a large podcast grew
(about 155 MB for a 20 MB feed on the Kompakt) for as long as the app runs.

```go
func ParseBodyBytes(body []byte) ([]byte, error) {
	if len(body) >= freeAfterBytes { // 1 << 20
		defer debug.FreeOSMemory()
	}
	return parseBytes(body)
}
```

Built with Go 1.27.5, gomobile at the golang.org/x/mobile version in the tag's go.mod, NDK
28.2.13676358:

    CGO_LDFLAGS="-Wl,-z,max-page-size=16384" CGO_CFLAGS="-O2 -g -s -w" \
    gomobile bind -androidapi 23 -target=android -o gofeed-android-0.2.7-memfree.aar \
      github.com/spacecowboy/gofeed-android

When upstream offers this itself, go back to the Maven artifact and delete this folder.
