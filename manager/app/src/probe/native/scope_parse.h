#ifndef BMW_SCOPE_PARSE_H
#define BMW_SCOPE_PARSE_H
#include <stddef.h>
#include <stdint.h>
enum target { TARGET_SETTINGS=1,TARGET_HOME=2 };
struct record { unsigned pid,uid; char token[17]; };
const char *target_pkg(enum target t);
int target_uid_ok(enum target t,unsigned uid);
int pm_uid(const char *text,enum target t,unsigned *uid,int require_unique_uid);
int ams_record(const char *text,enum target t,unsigned uid,struct record *out);
int same_record(struct record a,struct record b);
int proc_cmdline(const char *buf,size_t size,enum target t);
int proc_status(const char *text,unsigned pid,unsigned uid);
int proc_start(const char *text,unsigned pid,uint64_t *start);
int focus_manager(const char *text);
int power_awake(const char *text);
int keyguard_clear(const char *text);
int can_send(int committed,int foreground,int same,int proc_valid,int pidfd_valid,int old_alive,int input_open);
#endif