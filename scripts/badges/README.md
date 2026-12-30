# 3D badges

`trace.py` reads the outlines from the Figma badge art. `build.py` models each badge in Blender.
The front has the symbol and the back has the hours. The number has the same size on every badge. The Android app draws the `.badge` files with OpenGL.
`pictures.py` draws the front of each badge as a small picture for lists.

To make the badges again, run these commands from the repository root:

```
python scripts/badges/trace.py . /tmp/outlines.json
blender -b -t 2 -P scripts/badges/build.py -- /tmp/outlines.json core/ui/src/main/assets/badges3d
python scripts/badges/pictures.py . core/ui/src/main/assets/badges3d
```

To get a `.blend` file and `.glb` files, add one more folder to the Blender command.
