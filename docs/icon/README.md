# SimpleTwitchChat icon

## The icon

`docs/icon/icon.png` is the current icon. Its SHA-256 is `4b09cd939c58c9d5f9c5721cb296126dc3073d09b1843fa29521a2320debb044`.

## Making the icon

The icon is a headless Blender Cycles render of the packed scene. Its regeneration reads only final.blend. The committed output scene or metadata is kept when the render writes one. Files for rejected candidates, earlier icons, capture harnesses, verification runs and duplicate round-3 copies were removed because this render does not read them.

## Regenerating

```sh
cd docs/icon/provenance && nix shell nixpkgs#blender --command blender --background final.blend -noaudio --threads 4 --render-output //stc-icon- --render-frame 1
```

Compare the regenerated pixels with the committed icon. Blender renders in this repository were run headless on CPU.
