# AMLL Core Background Renderers

QPlayer's Pixi and Mesh Gradient lyric backgrounds contain Java, SkSL and GLSL
ES ports of background renderers from @applemusic-like-lyrics/core. The
lyric-page cover playback animation is adapted from @applemusic-like-lyrics/react-full.

- Upstream project: https://github.com/amll-dev/applemusic-like-lyrics
- Upstream packages: packages/core, packages/react-full
- Upstream license: GNU Affero General Public License v3.0 only
- Upstream copyright: Copyright (c) 2022-2024 AMLL Contributors

Ported source areas:

- src/bg-render/pixi-renderer.ts (including its historical S-curve deformation)
- src/bg-render/mesh-renderer/index.ts
- src/bg-render/mesh-renderer/cp-presets.ts
- src/bg-render/mesh-renderer/cp-generate.ts
- src/bg-render/mesh-renderer/mesh.vert.glsl
- src/bg-render/mesh-renderer/mesh.frag.glsl
- packages/react-full/src/components/Cover/index.module.css

QPlayer modifications made in 2026:

- The PixiJS renderer and its filters were rewritten as SkSL and GLSL ES effects.
- The TypeScript/WebGL Mesh Gradient renderer was rewritten as shared Java
  geometry with Skia drawVertices on desktop and GLES on Android.
- The mesh fragment shader was adapted to SkSL and GLSL ES.
- Control-point presets were moved into a data resource.
- Album transitions and static rendering were integrated into QPlayer's desktop
  and Android lyric compositors.

The complete AGPL-3.0-only license is included beside this notice as LICENSE.
