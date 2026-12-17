{
  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    fenix = {
      url = "github:nix-community/fenix";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs = {
    nixpkgs,
    fenix,
    ...
  }: let
    inherit (nixpkgs) lib;
    # Host platforms supported by both nixpkgs and the Android NDK.
    forAllSystems = lib.genAttrs ["x86_64-linux" "aarch64-darwin"];
  in {
    devShells = forAllSystems (system: let
      pkgs = import nixpkgs {
        inherit system;
        config = {
          allowUnfree = true;
          android_sdk.accept_license = true;
        };
      };

      common = [pkgs.jdk17 pkgs.cargo-ndk];
      javaHome = pkgs.jdk17.home;

      buildToolsVersion = "36.0.0";
      android = pkgs.androidenv.composeAndroidPackages {
        platformVersions = ["36"];
        buildToolsVersions = [buildToolsVersion];
        includeNDK = true;
        ndkVersion = "28.2.13676358";
        includeCmake = false;
        toolsVersion = null;
      };
      sdk = "${android.androidsdk}/libexec/android-sdk";

      rust = with fenix.packages.${system};
        combine [
          stable.rustc
          stable.cargo
          targets.aarch64-linux-android.stable.rust-std
          targets.armv7-linux-androideabi.stable.rust-std
          targets.x86_64-linux-android.stable.rust-std
        ];
    in {
      default = pkgs.mkShell ({
          name = "android";
          packages = common ++ [pkgs.android-tools];
          JAVA_HOME = javaHome;

          shellHook = ''
            export ANDROID_HOME="$HOME/.android/Sdk"
            export ANDROID_SDK_ROOT="$ANDROID_HOME"
            export ANDROID_NDK_ROOT="$ANDROID_NDK_HOME"
            export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
          '';
        }
        // lib.optionalAttrs pkgs.stdenv.hostPlatform.isLinux {
          NIX_LD = pkgs.stdenv.cc.bintools.dynamicLinker;
          NIX_LD_LIBRARY_PATH = lib.makeLibraryPath [pkgs.zlib pkgs.stdenv.cc.cc.lib];
        });

      full = pkgs.mkShell {
        name = "android-full";
        packages = common ++ [android.androidsdk android.ndk-bundle rust pkgs.just];
        JAVA_HOME = javaHome;
        ANDROID_HOME = sdk;
        ANDROID_SDK_ROOT = sdk;
        ANDROID_NDK_HOME = "${sdk}/ndk-bundle";
        ANDROID_NDK_ROOT = "${sdk}/ndk-bundle";

        shellHook = ''
          # Keep rustup proxies in ~/.cargo/bin from shadowing the Fenix toolchain.
          export PATH="${lib.makeBinPath [rust pkgs.cargo-ndk]}:$PATH"
          export GRADLE_OPTS="''${GRADLE_OPTS:-} -Dorg.gradle.project.android.aapt2FromMavenOverride=$ANDROID_HOME/build-tools/${buildToolsVersion}/aapt2"
        '';
      };
    });

    formatter = forAllSystems (system: with (import nixpkgs {inherit system;}); writeShellScriptBin "fmt" "${lib.getExe alejandra} .");
  };
}
