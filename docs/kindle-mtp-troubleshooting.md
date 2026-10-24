# Kindle USB / MTP troubleshooting

Shiori only checks who owns the USB interface after libmtp reports the Kindle as busy. On macOS it reads the interface's `UsbExclusiveOwner` from IOKit; it does not guess from which apps happen to be running, and it never terminates a process.

## If Shiori names a holder

Quit the named application and press **Retry copy**. A process name such as `ptpcamerad` or `icdd` is a macOS Image Capture service, not Calibre:

1. Quit Image Capture, Photos, Preview, or Google Drive if one is open.
2. Keep the Kindle awake and unlocked, then reconnect it and retry.
3. Do not kill `ptpcamerad` or `icdd`. macOS can restart these system services immediately, and killing them is not a durable fix.
4. Image Capture's **Connecting this device opens → No application** option only prevents an app from opening automatically; it does not prevent `ptpcamerad` from claiming a PTP/MTP interface.

If another transfer app is named (Calibre, OpenMTP, or Android File Transfer), close that app before retrying; only one application should access the MTP device at a time. When macOS keeps claiming the interface, use the Kindle's supported transfer route instead. Amazon's Send to Kindle app provides **Tools → USB File Manager** for supported Kindle Scribe and 2024-or-newer devices: [Amazon USB transfer instructions](https://digprjsurvey.amazon.com/csad/help/node/TCUBEdEkbIhK07ysFu).

## Inspect the macOS owner manually

After the app reports busy, this read-only command shows USB host interfaces and their exclusive owner (when macOS reports one):

```sh
ioreg -l -w0 -r -c IOUSBHostInterface -k "USB Vendor Name" -k "USB Product Name" -k UsbExclusiveOwner
```

Look for the Kindle's product name and a line such as `"UsbExclusiveOwner" = "pid 123, ptpcamerad"`. If no owner is listed, wake and unlock the Kindle, disconnect/reconnect it, and retry; the Kindle may be locked or the MTP interface may not be available.

Apple's [Image Capture guide](https://support.apple.com/en-asia/guide/image-capture/imgcp1030/mac) describes per-device auto-open behavior. That setting is not a switch for disabling macOS's PTP/MTP service.
