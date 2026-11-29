# Development shell for running the desktop app on NixOS: `nix-shell kmp/shell.nix`.
#
# Nucleus' Tao backend, Skiko and miniaudio dlopen system libraries (libwayland-egl,
# libEGL, GTK, xkbcommon, libpulse, libasound). NixOS has no global library
# directory, so expose them through LD_LIBRARY_PATH. /run/opengl-driver/lib holds
# the host's GPU drivers on NixOS.
{ pkgs ? import <nixpkgs> { } }:

let
  runtimeLibs = with pkgs; [
    wayland
    libglvnd
    libxkbcommon
    gtk3
    glib
    cairo
    pango
    gdk-pixbuf
    atk
    fontconfig
    freetype
    libx11
    libxcursor
    libxi
    libxrandr
    libxext
    libxrender
    libxcb
    alsa-lib
    libpulseaudio
    dbus
    webkitgtk_4_1
    libsoup_3
    zlib
    stdenv.cc.cc.lib
  ];
in
pkgs.mkShell {
  packages = [ pkgs.pkg-config pkgs.cmake pkgs.gnumake pkgs.nasm ];
  # Headers for desktopApp's native/webview (the WebKitGTK system-WebView backend).
  buildInputs = with pkgs; [ gtk3 webkitgtk_4_1 ];
  shellHook = ''
    export LD_LIBRARY_PATH="/run/opengl-driver/lib:${pkgs.lib.makeLibraryPath runtimeLibs}''${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
    # WebKitGTK uses GIO's TLS backend for HTTPS, including in its network child.
    export GIO_EXTRA_MODULES="${pkgs.glib-networking}/lib/gio/modules''${GIO_EXTRA_MODULES:+:$GIO_EXTRA_MODULES}"
  '';
}
