{
  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs = { nixpkgs, ... }: {
    devShells = nixpkgs.lib.genAttrs [ "x86_64-linux" "aarch64-darwin" ] (system:
      let
        pkgs = import nixpkgs {
          inherit system;
          config = { allowUnfree = true; android_sdk.accept_license = true; };
        };
        sdk = (pkgs.androidenv.composeAndroidPackages {
          platformVersions = [ "37.2" ];
          buildToolsVersions = [ "37.0.0" ];
        }).androidsdk;
        # nixpkgs builds perfetto without it.
        traceProcessor = pkgs.stdenv.mkDerivation {
          name = "trace_processor_shell-60.0";
          src = pkgs.fetchurl ({
            x86_64-linux = {
              url = "https://commondatastorage.googleapis.com/perfetto-luci-artifacts/v60.0/linux-amd64/trace_processor_shell";
              sha256 = "57f1f64decc7be0b8251d9ad15e2917efbb737c0ca7b320ad3211a419f3f20cf";
            };
            aarch64-darwin = {
              url = "https://commondatastorage.googleapis.com/perfetto-luci-artifacts/v60.0/mac-arm64/trace_processor_shell";
              sha256 = "754ec17064748926fc4648b381e7f1987875d81d8a776366e4c0d85b170ae894";
            };
          }.${system});
          dontUnpack = true;
          nativeBuildInputs = pkgs.lib.optional pkgs.stdenv.isLinux pkgs.autoPatchelfHook;
          buildInputs = [ pkgs.stdenv.cc.cc.lib ];
          installPhase = "install -Dm755 $src $out/bin/trace_processor_shell";
        };
      in
      {
        default = pkgs.mkShell {
          packages = [ sdk pkgs.jdk21 ];
          ANDROID_HOME = "${sdk}/libexec/android-sdk";
          shellHook = "unset ANDROID_SDK_ROOT";
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/libexec/android-sdk/build-tools/37.0.0/aapt2";
        };
        benchmark = pkgs.mkShell { packages = [ sdk pkgs.python3 traceProcessor ]; };
        icon = pkgs.mkShell { packages = [ (pkgs.python3.withPackages (p: [ p.numpy p.shapely p.pillow ])) ]; };
      });
  };
}
