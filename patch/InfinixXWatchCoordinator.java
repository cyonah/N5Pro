/*  Infinix XWatch N5 Pro support for Gadgetbridge (experimental).

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version. */
package nodomain.freeyourgadget.gadgetbridge.devices.infinix;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;

import java.util.regex.Pattern;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.activities.devicesettings.DeviceSpecificSettings;
import nodomain.freeyourgadget.gadgetbridge.devices.AbstractBLEDeviceCoordinator;
import nodomain.freeyourgadget.gadgetbridge.devices.InstallHandler;
import nodomain.freeyourgadget.gadgetbridge.devices.InfinixXWatchHeartRateSampleProvider;
import nodomain.freeyourgadget.gadgetbridge.devices.InfinixXWatchSpo2SampleProvider;
import nodomain.freeyourgadget.gadgetbridge.devices.InfinixXWatchStressSampleProvider;
import nodomain.freeyourgadget.gadgetbridge.devices.SampleProvider;
import nodomain.freeyourgadget.gadgetbridge.devices.TimeSampleProvider;
import nodomain.freeyourgadget.gadgetbridge.entities.DaoSession;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.model.ActivitySample;
import nodomain.freeyourgadget.gadgetbridge.model.HeartRateSample;
import nodomain.freeyourgadget.gadgetbridge.model.Spo2Sample;
import nodomain.freeyourgadget.gadgetbridge.model.StressSample;
import nodomain.freeyourgadget.gadgetbridge.service.DeviceSupport;
import nodomain.freeyourgadget.gadgetbridge.service.devices.infinix.InfinixXWatchSupport;

public class InfinixXWatchCoordinator extends AbstractBLEDeviceCoordinator {
    @Override
    protected Pattern getSupportedDeviceName() {
        // Advertised name seen in a GATT browser. The old "XWatch" driver matches
        // "XWatch.*" and is narrowed by apply_patch.py so it no longer claims this watch.
        return Pattern.compile("XWatch N5 Pro.*");
    }

    @Override
    public String getManufacturer() {
        return "Infinix";
    }

    @Override
    public int getDeviceNameResource() {
        return R.string.devicetype_infinix_xwatch_n5_pro;
    }

    /** Older Gadgetbridge versions create the support class from this; newer ones use createDeviceSupport below. */
    @NonNull
    public Class<? extends DeviceSupport> getDeviceSupportClass(final GBDevice device) {
        return InfinixXWatchSupport.class;
    }

    // @@CREATE_DEVICE_SUPPORT@@

    /** Shows the alarm icon in Gadgetbridge; the watch answered an alarm-count query with 5 (probable). */
    @Override
    public int getAlarmSlotCount(final GBDevice device) {
        return 5;
    }

    /** The watch settings screen (toggles and hour pickers); the changes are sent by InfinixXWatchSupport. */
    @Override
    public DeviceSpecificSettings getDeviceSpecificSettings(final GBDevice device) {
        final DeviceSpecificSettings settings = new DeviceSpecificSettings();
        settings.addRootScreen(R.xml.devicesettings_infinix_xwatch);
        return settings;
    }

    @Override
    public DeviceKind getDeviceKind(@NonNull final GBDevice device) {
        return DeviceKind.WATCH;
    }

    /** Offers watch-face files (.wf) for installation; every other file is declined. */
    @Override
    public InstallHandler findInstallHandler(final Uri uri, @NonNull final Bundle options, @NonNull final Context context) {
        final InfinixXWatchInstallHandler handler = new InfinixXWatchInstallHandler(uri, context);
        return handler.isValid() ? handler : null;
    }

    // ---------------------------------------------------------------- what the watch can do (dashboard)

    /**
     * Shows the install button on the watch's card in the device list. It opens a file picker, so a watch-face
     * (.wf) file can be chosen directly, without relying on a file manager offering Gadgetbridge for that type.
     */
    @Override
    public boolean supportsFlashing(@NonNull final GBDevice device) {
        return true;
    }

    @Override
    public boolean supportsDataFetching(@NonNull final GBDevice device) {
        return true;
    }

    @Override
    public boolean supportsActivityTracking(@NonNull final GBDevice device) {
        return true;
    }

    @Override
    public boolean supportsHeartRateMeasurement(@NonNull final GBDevice device) {
        return true;
    }

    @Override
    public boolean supportsStressMeasurement(@NonNull final GBDevice device) {
        return true;
    }

    @Override
    public boolean supportsSpo2(@NonNull final GBDevice device) {
        return true;
    }

    /** Sleep is decoded but not stored yet. */
    @Override
    public boolean supportsSleepMeasurement(@NonNull final GBDevice device) {
        return true;
    }

    // ---------------------------------------------------------------- sample providers

    @Override
    public SampleProvider<? extends ActivitySample> getSampleProvider(final GBDevice device, final DaoSession session) {
        return new InfinixXWatchActivitySampleProvider(device, session);
    }

    @Override
    public TimeSampleProvider<? extends StressSample> getStressSampleProvider(@NonNull final GBDevice device, @NonNull final DaoSession session) {
        return new InfinixXWatchStressSampleProvider(device, session);
    }

    @Override
    public TimeSampleProvider<? extends HeartRateSample> getHeartRateManualSampleProvider(@NonNull final GBDevice device, @NonNull final DaoSession session) {
        return new InfinixXWatchHeartRateSampleProvider(device, session);
    }

    @Override
    public TimeSampleProvider<? extends Spo2Sample> getSpo2SampleProvider(@NonNull final GBDevice device, @NonNull final DaoSession session) {
        return new InfinixXWatchSpo2SampleProvider(device, session);
    }
}
