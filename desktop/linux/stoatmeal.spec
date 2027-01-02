# The app brings its own Java, which must be left exactly as it was built
%global debug_package %{nil}
%global __os_install_post %{nil}
%global _build_id_links none
%global _binary_payload w19.zstdio

Name:           stoatmeal
Version:        %{app_version}
Release:        1
Summary:        Chat and voice for Stoat communities
License:        AGPL-3.0-only
URL:            https://github.com/MatthewGriffin/stoatmeal
AutoReqProv:    no
# What the app was called up to 1.1.0
Obsoletes:      ermine < 1.2.0
# By file instead of by package, as Fedora and openSUSE name their packages differently
Requires:       libGL.so.1()(64bit)
Requires:       libX11.so.6()(64bit)
Requires:       libXext.so.6()(64bit)
Requires:       libXi.so.6()(64bit)
Requires:       libXrender.so.1()(64bit)
Requires:       libXtst.so.6()(64bit)
Requires:       libasound.so.2()(64bit)
Requires:       libfontconfig.so.1()(64bit)
Requires:       xdg-utils
# For sharing the screen or camera in a call. By file again, and openSUSE has a package of its own.
Recommends:     libgstapp-1.0.so.0()(64bit)
Recommends:     (pipewire-gstreamer or gstreamer-plugin-pipewire)

%description
Stoatmeal is an app for Stoat servers, wherever they are hosted.

%install
mkdir -p %{buildroot}/opt %{buildroot}%{_bindir}
cp -a %{app_dir} %{buildroot}/opt/stoatmeal
ln -s /opt/stoatmeal/bin/Stoatmeal %{buildroot}%{_bindir}/stoatmeal
install -Dm644 %{desktop_file} %{buildroot}%{_datadir}/applications/%{app_id}.desktop
install -Dm644 %{icon_file} %{buildroot}%{_datadir}/icons/hicolor/512x512/apps/%{app_id}.png

%files
/opt/stoatmeal
%{_bindir}/stoatmeal
%{_datadir}/applications/%{app_id}.desktop
%{_datadir}/icons/hicolor/512x512/apps/%{app_id}.png
