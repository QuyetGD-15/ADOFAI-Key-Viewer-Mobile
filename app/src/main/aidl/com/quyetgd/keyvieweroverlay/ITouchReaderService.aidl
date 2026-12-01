package com.quyetgd.keyvieweroverlay;

import android.os.ParcelFileDescriptor;

interface ITouchReaderService {
    void destroy() = 16777114;
    String getEventDevicesInfo() = 1;
    ParcelFileDescriptor openTouchPipe(String devicePath) = 2;
    void stopReading() = 3;
}
