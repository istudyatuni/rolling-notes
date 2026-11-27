{
  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
  };

  outputs = { nixpkgs, ... }: let
    system = "x86_64-linux";
    pkgs = import nixpkgs { inherit system; };
  in {
    devShells.${system}.default =
      (pkgs.buildFHSEnv {
        name = "android-dev";

        targetPkgs = pkgs: with pkgs; [
          jdk17
          android-tools

          zlib
          stdenv.cc.cc.lib
        ];

        profile = ''
          export JAVA_HOME="${pkgs.jdk17.home}"

          export ANDROID_HOME="$HOME/.android/Sdk"
          export ANDROID_SDK_ROOT="$ANDROID_HOME"
          export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"

          export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"

          # override prompt name
          export name="android-dev"
        '';

        runScript = "bash";
      }).env;
  };
}
