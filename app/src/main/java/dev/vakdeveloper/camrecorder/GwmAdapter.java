package dev.vakdeveloper.camrecorder;

import android.content.*;
import android.content.pm.*;
import android.os.*;

/** Read-only subset of the V35 adapter used by both the recorder and the access probe. */
final class GwmAdapter {
    static final String GET="com.gwm.android.adapter.permission.GET_DATA";
    private static final String SERVER="com.gwm.android.adapter.server";
    static final ComponentName COMPONENT=new ComponentName(SERVER,SERVER+".GwmAdapterService");
    private static final String INTERFACE="com.gwm.android.adapter.IGwmAdapterService";

    static Intent intent(Context context) throws PackageManager.NameNotFoundException {
        ServiceInfo info=context.getPackageManager().getServiceInfo(COMPONENT,0);
        if (!info.exported || (info.applicationInfo.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP))==0)
            throw new SecurityException("Штатная служба не подтверждена");
        return new Intent().setComponent(COMPONENT);
    }

    // V35 listener registration uses package, optional IDs and the same callback on removal.
    static boolean listen(Context app,IBinder service,String[] ids,IBinder callback) throws RemoteException {
        if (!INTERFACE.equals(service.getInterfaceDescriptor())) return false;
        Parcel in=Parcel.obtain(),out=Parcel.obtain();
        try {
            in.writeInterfaceToken(INTERFACE);
            in.writeString(app.getPackageName());
            if (ids!=null) in.writeStringArray(ids);
            in.writeStrongBinder(callback);
            if (!service.transact(ids==null?4:3,in,out,0)) return false;
            out.readException();
            return out.readInt()!=0;
        } finally { in.recycle(); out.recycle(); }
    }

    static String[] read(Context context,IBinder service,String[] ids) throws RemoteException {
        if (!INTERFACE.equals(service.getInterfaceDescriptor())) throw new RemoteException("Неизвестный интерфейс GWM");
        Parcel request=Parcel.obtain(), reply=Parcel.obtain();
        try {
            // IGwmAdapterService.getData(request) -> String[]. Send our own package,
            // requested data IDs, no values and the synchronous read flag.
            request.writeInterfaceToken(INTERFACE);
            request.writeInt(1);
            request.writeString(context.getPackageName());
            request.writeStringArray(ids);
            request.writeStringArray(null);
            request.writeInt(1);
            if (!service.transact(IBinder.FIRST_CALL_TRANSACTION,request,reply,0))
                throw new RemoteException("Метод чтения не поддерживается");
            reply.readException();
            return reply.createStringArray();
        } finally { reply.recycle(); request.recycle(); }
    }
}
