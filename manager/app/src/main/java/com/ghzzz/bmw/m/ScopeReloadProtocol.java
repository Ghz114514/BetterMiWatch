package com.ghzzz.bmw.m;

import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import java.security.MessageDigest;

/** One fixed request, no payload, no exported app component and no shell command. */
public final class ScopeReloadProtocol {
    private ScopeReloadProtocol() {}
    public static final String TARGET = "com.xiaomi.miwear.settings";
    public static final String HOME = "com.xiaomi.miwear.home";
    public static final String HOME_ACTION = "com.ghzzz.bmw.m.RELOAD_HOME_PROCESS_V1";
    public static final String HOME_RECEIVER_PERMISSION = HOME + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION";
    private static final String HOME_SIGNER = "ACD34B850C0F3D743E4E22F564A711AC4EF5DF9464296D490BFDCCE237C4E9FF";
    public static final String OWNER = "com.ghzzz.bmw.m";
    public static final String ACTION = OWNER + ".RELOAD_SETTINGS_PROCESS_V1";
    public static final String PERMISSION = OWNER + ".permission.RELOAD_SCOPE";
    public static final String RECEIVER_PERMISSION = "android.permission.WRITE_SECURE_SETTINGS";
    public static final int ACCEPTED = 0x42574d31;
    public static final String HOME_EXIT_PID=OWNER+".home_exit_pid";
    public static final String HOME_EXIT_TOKEN=OWNER+".home_exit_witness";

    public static Intent request() {
        return new Intent(ACTION).setPackage(TARGET)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY);
    }

    public static Intent homeRequest() {
        return new Intent(HOME_ACTION).setPackage(HOME)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY);
    }

    public static boolean accepts(Intent intent) { return exactRequest(intent, TARGET, ACTION); }
    public static boolean acceptsHome(Intent intent) { return exactRequest(intent, HOME, HOME_ACTION); }
    private static boolean exactRequest(Intent intent,String target,String action) {
        return intent != null && action.equals(intent.getAction())
                && target.equals(intent.getPackage()) && intent.getComponent() == null
                && intent.getSelector() == null && intent.getData() == null && intent.getType() == null
                && intent.getClipData() == null && intent.getCategories() == null
                && (intent.getExtras() == null || intent.getExtras().isEmpty())
                && (intent.getFlags() & Intent.FLAG_RECEIVER_REGISTERED_ONLY) != 0
                && (intent.getFlags() & ~(Intent.FLAG_RECEIVER_REGISTERED_ONLY |
                    Intent.FLAG_EXCLUDE_STOPPED_PACKAGES)) == 0;
    }

    public static boolean ownsPermission(PackageManager pm) {
        try {
            PermissionInfo info = pm.getPermissionInfo(PERMISSION, 0);
            return OWNER.equals(info.packageName)
                    && info.protectionLevel == PermissionInfo.PROTECTION_SIGNATURE
                    && pm.checkPermission(PERMISSION, OWNER) == PackageManager.PERMISSION_GRANTED;
        } catch (Exception unavailable) {
            return false;
        }
    }

    public static boolean homeMainProcess(String application,String process,int uid,int verifiedUid,String[] packages) {
        return HOME.equals(application) && HOME.equals(process) && uid>=10000 && uid<100000 && uid==verifiedUid
                && packages!=null && packages.length==1 && HOME.equals(packages[0]);
    }

    /** Only the particular installed Xiaomi platform-signed Home, with an unshared app UID. */
    @SuppressWarnings("deprecation")
    public static boolean homeAvailable(PackageManager pm) {
        try {
            PackageInfo pi=pm.getPackageInfo(HOME,PackageManager.GET_SIGNING_CERTIFICATES);
            ApplicationInfo a=pi.applicationInfo;
            if(!HOME.equals(pi.packageName)||a==null||!a.enabled||!HOME.equals(a.processName)
                    ||(a.flags&ApplicationInfo.FLAG_SYSTEM)==0||(a.flags&ApplicationInfo.FLAG_SUSPENDED)!=0
                    ||!homeMainProcess(a.packageName,a.processName,a.uid,a.uid,pm.getPackagesForUid(a.uid))
                    ||pi.signingInfo==null||pi.signingInfo.hasMultipleSigners())return false;
            Signature[] signatures=pi.signingInfo.getApkContentsSigners();
            if(signatures==null||signatures.length!=1||signatures[0]==null)return false;
            byte[] h=MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
            for(int i=0;i<h.length;i++)
                if((h[i]&255)!=Integer.parseInt(HOME_SIGNER.substring(2*i,2*i+2),16))return false;
            PermissionInfo permission=pm.getPermissionInfo(HOME_RECEIVER_PERMISSION,0);
            return HOME.equals(permission.packageName)&&permission.protectionLevel==PermissionInfo.PROTECTION_SIGNATURE
                    &&pm.checkPermission(HOME_RECEIVER_PERMISSION,HOME)==PackageManager.PERMISSION_GRANTED;
        } catch(Exception denied){return false;}
    }

    private static boolean rootSigner(PackageInfo info,String hex) throws Exception {
        if(info.signingInfo==null||info.signingInfo.hasMultipleSigners())return false;
        Signature[] signatures=info.signingInfo.getApkContentsSigners();
        if(signatures==null||signatures.length!=1||signatures[0]==null)return false;
        byte[] h=MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
        for(int i=0;i<h.length;i++)if((h[i]&255)!=Integer.parseInt(hex.substring(2*i,2*i+2),16))return false;
        return true;
    }
    @SuppressWarnings("deprecation")
    public static int rootTargetUid(PackageManager pm,boolean home) {
        try {
            String pkg=home?HOME:TARGET;
            PackageInfo pi=pm.getPackageInfo(pkg,PackageManager.GET_SIGNING_CERTIFICATES);
            ApplicationInfo a=pi.applicationInfo;
            if(!pkg.equals(pi.packageName)||a==null||!a.enabled||!pkg.equals(a.packageName)||
                !pkg.equals(a.processName)||(a.flags&ApplicationInfo.FLAG_SYSTEM)==0||
                (a.flags&ApplicationInfo.FLAG_SUSPENDED)!=0||!rootSigner(pi,HOME_SIGNER))return -1;
            if(home)return homeAvailable(pm)&&homeMainProcess(pkg,pkg,a.uid,a.uid,pm.getPackagesForUid(a.uid))?a.uid:-1;
            if(a.uid!=1000)return -1;
            ActivityInfo route=pm.getActivityInfo(new ComponentName(TARGET,TARGET+".MainSettingsActivity"),0);
            return route!=null&&route.applicationInfo!=null&&route.applicationInfo.uid==1000&&
                TARGET.equals(route.packageName)&&TARGET.equals(route.processName)&&route.enabled&&route.exported&&
                (TARGET+".MainSettingsActivity").equals(route.name)&&route.targetActivity==null?a.uid:-1;
        }catch(Exception unavailable){return -1;}
    }
    @SuppressWarnings("deprecation")
    public static boolean rootOwnerTrusted(PackageManager pm,int uid) {
        try {
            PackageInfo pi=pm.getPackageInfo(OWNER,PackageManager.GET_SIGNING_CERTIFICATES);
            return pi.applicationInfo!=null&&pi.applicationInfo.enabled&&OWNER.equals(pi.packageName)&&
                OWNER.equals(pi.applicationInfo.packageName)&&OWNER.equals(pi.applicationInfo.processName)&&
                senderMatches(uid,OWNER,pi.applicationInfo.uid,pm.getPackagesForUid(uid))&&
                rootSigner(pi,"4C04A837258EAF5C8793914BDFE6C042D2BF2CD200035EB29CCEDB659CC6BF33");
        }catch(Exception unavailable){return false;}
    }

    public static boolean ownMainProcess(String application, String process, int uid) {
        return TARGET.equals(application) && TARGET.equals(process) && uid == 1000;
    }

    public static boolean senderMatches(int actualUid, String actualPackage, int verifiedUid,
                                        String[] packagesForUid) {
        return OWNER.equals(actualPackage) && actualUid >= 10000 && actualUid == verifiedUid
                && packagesForUid != null && packagesForUid.length == 1 && OWNER.equals(packagesForUid[0]);
    }
}