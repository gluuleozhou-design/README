# GUI preview (offline)

Renders Wraith's real menu code to PNG without Minecraft: the compile-only stubs from `stubgen`
are patched into a tiny runtime (`patch.py`) where `DrawContext`, `MatrixStack` and the vertex
consumer feed a small software rasterizer (`harness/Raster.java`) and text goes through the
client's own TTF fonts with Minecraft's sizing (`harness/Fonts.java`). Methods that only fail on
stub gaps are neutralised in a copy of the sources (`autostub.py`); nothing on the GUI path is.

    ./rebuild.sh
    java -cp classes harness.Main out=menu.png theme=Void at=2.6                # the menu, 2.6 s after opening
    java -cp classes harness.Main out=m.png screen=model model=Oblivion bg=backdrop.png
    java -cp classes harness.Main click=400,153@1.6@1 ...                       # right-click a row at 1.6 s
    java -cp classes harness.LotusShots lotuses.png                             # the four model lotuses
    java -cp classes harness.ModelTest                                          # offline model checks

Paths at the top of the scripts point at /home/claude; change them for your machine.

## Video (v1.7)

The harness can record the real menu as video, on a virtual clock (so every frame is on time however slow
the software renderer is) with the UI sounds logged:

    java -cp classes:rt harness.Video script=clip.txt out=clip.mp4 sounds=clip.snd theme=Void model=Oblivion scale=3 bg=backdrop.png

A script is one command per line: `wait S`, `move X Y S`, `drag X Y S`, `click [button]`, `press`, `release`,
`scroll N`, `key CODE`, `chars TEXT`, `theme NAME`, `model NAME`, `screen NAME`, `cursor on|off`,
`set FIELD VALUE` (coordinates in GUI units). `screen=title mode=title|models|card|notes|outro` renders the
film's title cards (`harness/TitleScreen`). `harness/LotusGallery out.png "Void,Ice"` draws every model's
edge-lit lotus per theme; `harness/GlowShots out.png Void` compares the original and edge-lit lotus.

`video/` holds the film tools: `clip.sh` (one clip), `snd.py` (sound log → the pack's WAVs), `music.py`
(ambient bed), `assemble.py` (crossfades, soundtrack, mux) and `shots.py` (stills). Paths at the top of each
are for the machine they were written on; change them for yours. Needs ffmpeg, numpy and scipy.

### Showcase (v1.8)

`video/song.py` writes the showcase track ('Bloom', 128 BPM, F minor, 50 bars, synthesized with numpy);
`video/showcase.py` cuts the music video to it bar by bar from harness footage rendered on black
(`TitleScreen` modes `stage` and `blast`, menu clips with `pre=menuIntro:Every open` or `Off`) and the
launcher recordings: 3D camera moves on the windows (OpenCV perspective warps with shadow, edge glow and
floor reflection), kinetic type, beat-synced zoom kicks, flashes, chromatic splits, glitch cuts, bloom,
grain and letterbox. `video/showmix.py` lays Wraith's own blasts and zaps over the song. Render in two
halves at most at a time (each process holds a few decoders; three at once ran out of memory at 8 GB).
