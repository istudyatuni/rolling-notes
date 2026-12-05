{
  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
  };

  outputs = { nixpkgs, ... }: let
    system = "x86_64-linux";
    pkgs = import nixpkgs { inherit system; };
  in {
    devShells.${system}.default = pkgs.mkShell {
      name = "android";

      packages = with pkgs; [
        jdk17
        android-tools
        cargo-ndk
      ];

      JAVA_HOME = pkgs.jdk17.home;

      NIX_LD = pkgs.stdenv.cc.bintools.dynamicLinker;
      NIX_LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath (with pkgs; [
        zlib
        stdenv.cc.cc.lib
      ]);

      shellHook = ''
        export ANDROID_HOME="$HOME/.android/Sdk"
        export ANDROID_SDK_ROOT="$ANDROID_HOME"
        export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"

        export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
      '';
    };
  };
}
