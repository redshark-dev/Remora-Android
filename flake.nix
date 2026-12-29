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
      in
      {
        default = pkgs.mkShell {
          packages = [ sdk pkgs.jdk21 ];
          ANDROID_HOME = "${sdk}/libexec/android-sdk";
          shellHook = "unset ANDROID_SDK_ROOT";
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/libexec/android-sdk/build-tools/37.0.0/aapt2";
        };
        icon = pkgs.mkShell { packages = [ (pkgs.python3.withPackages (p: [ p.numpy p.shapely p.pillow ])) ]; };
      });
  };
}
