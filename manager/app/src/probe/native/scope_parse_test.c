#include "scope_parse.h"
#ifdef _WIN32
__declspec(dllimport) __declspec(noreturn) void __stdcall ExitProcess(unsigned int);
void *memset(void *p,int c,size_t n){unsigned char *b=p;for(size_t i=0;i<n;i++)b[i]=(unsigned char)c;return p;}
void *memcpy(void *p,const void *s,size_t n){unsigned char *d=p;const unsigned char *b=s;for(size_t i=0;i<n;i++)d[i]=b[i];return p;}
#define CHECK(x,n) do{if(!(x))ExitProcess(n);}while(0)
#define FINISH() ExitProcess(0)
#else
#include <assert.h>
#define CHECK(x,n) assert(x)
#define FINISH() return
#endif
#define SETTINGS "com.xiaomi.miwear.settings"
#define HOME "com.xiaomi.miwear.home"
#define START "  All known processes:\n"
#define SH "  *APP* UID 1000 ProcessRecord{1ffc43c 17572:" SETTINGS "/1000}\n"
#define SB "    user #0 uid=1000 gids={1010}\n    packageList={" SETTINGS "}\n    pid=17572\n"
#define HH "  *APP* UID 10032 ProcessRecord{f9cedfb 17323:" HOME "/u0a32}\n"
#define HB "    user #0 uid=10032 gids={1010}\n    packageList={" HOME "}\n    pid=17323\n"
#ifdef _WIN32
void mainCRTStartup(void)
#else
void run_unit(void)
#endif
{
 struct record a={0},b={0};unsigned uid=0;uint64_t start=0;
 CHECK(ams_record(START SH SB,TARGET_SETTINGS,1000,&a)&&a.pid==17572,1);
 CHECK(ams_record(START HH HB,TARGET_HOME,10032,&b)&&b.pid==17323,2);
 CHECK(!same_record(a,b)&&same_record(a,a),3);
 CHECK(!ams_record(START HH HB HH HB,TARGET_HOME,10032,&b),4);
 CHECK(!ams_record(START SH "    user #0 uid=1000 gids={}\n    packageList={" SETTINGS ", com.android.phone}\n    pid=17572\n",TARGET_SETTINGS,1000,&a),5);
 CHECK(!ams_record(START "  *PERS* UID 1000 ProcessRecord{1ffc43c 17572:" SETTINGS "/1000}\n" SB,TARGET_SETTINGS,1000,&a),6);
 CHECK(!ams_record(START SH "    user #0 uid=1000 ISOLATED uid=99001 gids={}\n    packageList={" SETTINGS "}\n    pid=17572\n",TARGET_SETTINGS,1000,&a),7);
 CHECK(!ams_record(START SH "    user #0 uid=1000 gids={}\n    packageList={" SETTINGS "}\n    pid=999\n",TARGET_SETTINGS,1000,&a),8);
 CHECK(!ams_record(SH SB,TARGET_SETTINGS,1000,&a),9);
 CHECK(ams_record(START "  *APP* UID 1000 ProcessRecord{ab12 400:com.android.phone/1000}\n    user #0 uid=1000 gids={}\n    packageList={" SETTINGS ", com.android.phone}\n    pid=400\n" SH SB,TARGET_SETTINGS,1000,&a),10);
 CHECK(!ams_record(START "  *APP* UID 1000 ProcessRecord{ab12 400:com.android.phone/1000}\n    packageList={" SETTINGS "}\n",TARGET_SETTINGS,1000,&a),11);
 CHECK(pm_uid("package:" HOME " uid:10032\npackage:x uid:10033\n",TARGET_HOME,&uid,1)&&uid==10032,12);
 CHECK(!pm_uid("package:" HOME " uid:10032\npackage:x uid:10032\n",TARGET_HOME,&uid,1),13);
 CHECK(!pm_uid("package:" HOME " uid:1000\n",TARGET_HOME,&uid,0),14);
 CHECK(proc_cmdline(HOME "\0\0",sizeof(HOME "\0\0"),TARGET_HOME),15);
 CHECK(!proc_cmdline(HOME ":remote\0",sizeof(HOME ":remote\0"),TARGET_HOME),16);
 CHECK(!proc_cmdline(HOME "\0evil",sizeof(HOME "\0evil"),TARGET_HOME),17);
 CHECK(proc_status("State:\tS (sleeping)\nPid:\t17323\nTgid:\t17323\nUid:\t10032\t10032\t10032\t10032\n",17323,10032),18);
 CHECK(!proc_status("State:\tS\nPid:\t17323\nTgid:\t1\nUid:\t10032\t10032\t10032\t10032\n",17323,10032),19);
 CHECK(!proc_status("State:\tZ\nPid:\t17323\nTgid:\t17323\nUid:\t10032\t10032\t10032\t10032\n",17323,10032),20);
 CHECK(proc_start("17323 (has ) space) S 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 98765 0\n",17323,&start)&&start==98765,21);
 CHECK(!proc_start("17324 (same) S 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 98765 0\n",17323,&start),22);
 CHECK(focus_manager("  mCurrentFocus=Window{abcd u0 com.ghzzz.bmw.m/com.ghzzz.bmw.m.ManagerActivity}\n  mFocusedApp=ActivityRecord{abcd u0 com.ghzzz.bmw.m/.ManagerActivity t33}\n"),23);
 CHECK(!focus_manager("  mCurrentFocus=Window{abcd u0 com.ghzzz.bmw.m/com.ghzzz.bmw.m.ManagerActivity}\n  mFocusedApp=ActivityRecord{abcd u0 bad/.Other t33}\n"),24);
 CHECK(power_awake("  mWakefulness=Awake\n")&&!power_awake("  mWakefulness=Asleep\n"),25);
 CHECK(keyguard_clear("  mKeyguardShowing=false\n  mAodShowing=false\n  mKeyguardGoingAway=false\n")&&!keyguard_clear("  mKeyguardShowing=true\n  mAodShowing=false\n  mKeyguardGoingAway=false\n"),26);
 CHECK(!keyguard_clear("  mKeyguardShowing=false\n"),27);
 CHECK(can_send(1,1,1,1,1,1,1),28);
 CHECK(!can_send(0,1,1,1,1,1,1)&&!can_send(1,0,1,1,1,1,1)&&!can_send(1,1,0,1,1,1,1)&&!can_send(1,1,1,0,1,1,1)&&!can_send(1,1,1,1,0,1,1)&&!can_send(1,1,1,1,1,0,1)&&!can_send(1,1,1,1,1,1,0),29);
 FINISH();
}