#define _GNU_SOURCE
#include "scope_parse.h"
#include <sys/types.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <sys/prctl.h>
#include <unistd.h>
#include <fcntl.h>
#include <poll.h>
#include <time.h>
#include <signal.h>
#include <errno.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>

#define CAP (1024u*1024u*3u)
static char *scratch;
static long long end_ms;
static long long nowms(void){struct timespec t;if(clock_gettime(CLOCK_MONOTONIC,&t))return -1;return (long long)t.tv_sec*1000+t.tv_nsec/1000000;}
static int waitms(long long deadline){
 long long n=nowms();if(n<0||n>=deadline||n>=end_ms)return 0;
 long long a=deadline-n,b=end_ms-n;return (int)(a<b?a:b);
}
static int result(const char *s){printf("BMW_RESULT:%s\n",s);fflush(stdout);return 0;}
static int trusted_binary(const char *path){
 struct stat s;
 return !stat(path,&s)&&S_ISREG(s.st_mode)&&(s.st_uid==0||s.st_uid==1000)&&!(s.st_mode&0022)&&(s.st_mode&0111);
}
static int self_path(void){
 char p[1024];ssize_t n=readlink("/proc/self/exe",p,sizeof(p)-1);
 if(n<1||n==(ssize_t)(sizeof(p)-1))return 0;p[n]=0;
 const char *suffix="/lib/arm/libbmw_scope_root.so";
 size_t z=strlen(suffix);
 if(strncmp(p,"/data/app/",10)||!strstr(p,"/com.ghzzz.bmw.m-")||((size_t)n<=z)||strcmp(p+n-z,suffix))return 0;
 return trusted_binary(p);
}
/* Only fixed system commands below. No shell, arbitrary commands, file writes or target arguments
 * other than the compiled enumeration. A failed child capture aborts the entire helper. */
static int capture(char *const argv[]){
 if(!trusted_binary(argv[0]))return 0;
 int fd[2];if(pipe2(fd,O_CLOEXEC))return 0;
 pid_t parent=getpid(),child=fork();
 if(child<0){close(fd[0]);close(fd[1]);return 0;}
 if(child==0){
  if(prctl(PR_SET_PDEATHSIG,SIGTERM)||getppid()!=parent)_exit(126);
  int nullfd=open("/dev/null",O_RDWR|O_CLOEXEC);if(nullfd<0)_exit(126);
  if(dup2(nullfd,0)<0||dup2(fd[1],1)<0||dup2(nullfd,2)<0)_exit(126);
  close(fd[0]);close(fd[1]);close(nullfd);
  char *const env[]={"PATH=/system/bin:/system/xbin","LANG=C","LC_ALL=C","ANDROID_ROOT=/system","ANDROID_DATA=/data",NULL};
  execve(argv[0],argv,env);_exit(127);
 }
 close(fd[1]);size_t total=0;long long deadline=nowms()+6000;
 int ok=0,st=0;
 for(;;){
  int remain=waitms(deadline);if(!remain)break;
  struct pollfd p={fd[0],POLLIN|POLLHUP,0};int n=poll(&p,1,remain);
  if(n<0&&errno==EINTR)continue;
  if(n<=0||p.revents&(POLLERR|POLLNVAL))break;
  if(total>=CAP)break;
  ssize_t got=read(fd[0],scratch+total,CAP-total);
  if(got<0&&errno==EINTR)continue;
  if(got<0)break;
  if(got==0){ok=1;break;}total+=(size_t)got;
 }
 close(fd[0]);
 if(!ok)return 0; /* parent exits; DEATHSIG covers own read-only child if needed */
 while(waitms(deadline)){
  pid_t w=waitpid(child,&st,WNOHANG);
  if(w==child){scratch[total]=0;return WIFEXITED(st)&&WEXITSTATUS(st)==0;}
  if(w<0&&errno!=EINTR)return 0;
  struct timespec t={0,20*1000*1000};nanosleep(&t,NULL);
 }
 return 0;
}
static int collect_uid(enum target t,unsigned *uid){
 char *all[]={"/system/bin/cmd","package","list","packages","-U","--user","0",NULL};
 char *sys[]={"/system/bin/cmd","package","list","packages","-s","-U","--user","0",(char*)target_pkg(t),NULL};
 unsigned a,b;
 if(!capture(all)||!pm_uid(scratch,t,&a,t==TARGET_HOME))return 0;
 if(!capture(sys)||!pm_uid(scratch,t,&b,0)||a!=b)return 0;
 *uid=a;return 1;
}
static int collect_ams(enum target t,unsigned uid,struct record *r){
 char *args[]={"/system/bin/dumpsys","-t","4","activity","processes",(char*)target_pkg(t),NULL};
 return capture(args)&&ams_record(scratch,t,uid,r);
}
static int foreground(void){
 char *w[]={"/system/bin/dumpsys","-t","4","window","displays",NULL};
 char *a[]={"/system/bin/dumpsys","-t","4","activity","activities",NULL};
 char *p[]={"/system/bin/dumpsys","-t","4","power",NULL};
 return capture(w)&&focus_manager(scratch)&&capture(a)&&keyguard_clear(scratch)&&capture(p)&&power_awake(scratch);
}
static int readproc(unsigned pid,const char *file,char *buf,size_t cap,size_t *n) {
 char p[96];if(snprintf(p,sizeof(p),"/proc/%u/%s",pid,file)<1)return 0;
 int fd=open(p,O_RDONLY|O_CLOEXEC|O_NOFOLLOW|O_NONBLOCK);if(fd<0)return 0;
 size_t done=0;int ok=0;
 while(done<cap-1){ssize_t r=read(fd,buf+done,cap-1-done);if(r<0&&errno==EINTR)continue;if(r<0)break;if(!r){ok=1;break;}done+=(size_t)r;}
 close(fd);if(!ok)return 0;buf[done]=0;*n=done;return 1;
}
static int proc_identity(enum target t,struct record r,uint64_t *start){
 char cmd[4096],status[16384],statbuf[4096];size_t n;
 return readproc(r.pid,"cmdline",cmd,sizeof(cmd),&n)&&proc_cmdline(cmd,n,t)
  &&readproc(r.pid,"status",status,sizeof(status),&n)&&proc_status(status,r.pid,r.uid)
  &&readproc(r.pid,"stat",statbuf,sizeof(statbuf),&n)&&proc_start(statbuf,r.pid,start);
}
static int old_alive(int pidfd){struct pollfd p={pidfd,POLLIN,0};return poll(&p,1,0)==0;}
static int gate_pipe_open(void){struct pollfd p={STDIN_FILENO,POLLIN|POLLHUP,0};return poll(&p,1,0)==0;}
static int wait_commit(void){
 const char commit[]="GO\n";size_t n=0;long long deadline=nowms()+8000;
 while(n<sizeof(commit)-1){
  int remain=waitms(deadline);if(!remain)return 0;
  struct pollfd p={STDIN_FILENO,POLLIN|POLLHUP,0};int rc=poll(&p,1,remain);
  if(rc<0&&errno==EINTR)continue;
  if(rc<=0||p.revents&(POLLERR|POLLHUP|POLLNVAL))return 0;
  char b;ssize_t got=read(STDIN_FILENO,&b,1);
  if(got!=1||b!=commit[n++])return 0;
 }
 return gate_pipe_open();
}
int main(int argc,char **argv){
 if(argc!=2||getuid()!=0||geteuid()!=0||!self_path())return result("DENIED_ROOT");
 enum target t=!strcmp(argv[1],"settings")?TARGET_SETTINGS:!strcmp(argv[1],"home")?TARGET_HOME:0;
 if(!t)return result("DENIED_TARGET");
 long long now=nowms();if(now<0)return result("DENIED_CLOCK");end_ms=now+42000;
 scratch=malloc(CAP+1);if(!scratch)return result("DENIED_MEMORY");
 unsigned uid;struct record original={0};uint64_t start=0,again=0;
 if(!collect_uid(t,&uid))return result("DENIED_PM");
 if(!collect_ams(t,uid,&original))return result("DENIED_AMS");
 if(!proc_identity(t,original,&start))return result("DENIED_PROC");
 int pidfd=(int)syscall(SYS_pidfd_open,(int)original.pid,0);
 if(pidfd<0)return result("DENIED_PIDFD");
 if(!proc_identity(t,original,&again)||again!=start||!old_alive(pidfd)){close(pidfd);return result("DENIED_PROC");}
 printf("BMW_READY:%u\n",uid);fflush(stdout);
 if(!wait_commit()){close(pidfd);return result("DENIED_COMMIT");}
 /* The trusted Manager has now rechecked installed target signer/UID, foreground, and unlock
  * and can still abort by closing stdin. Recheck actual system UID, foreground and tracked AMS
  * process membership; then compare the pinned process identity immediately before signaling. */
 unsigned uid2;struct record rechecked={0};
 if(!collect_uid(t,&uid2)||uid2!=uid){close(pidfd);return result("DENIED_PM");}
 if(!foreground()){close(pidfd);return result("DENIED_FOREGROUND");}
 if(!collect_ams(t,uid,&rechecked)||!same_record(original,rechecked)){close(pidfd);return result("DENIED_AMS");}
 int proc_ok=proc_identity(t,rechecked,&again)&&again==start;
 if(!can_send(1,1,1,proc_ok,pidfd>=0,old_alive(pidfd),gate_pipe_open())||!waitms(end_ms)){
  close(pidfd);return result("DENIED_CHANGED");
 }
 /* One and only one signal, via the inode-pinned pidfd. Never signal a numerical PID. */
 if(syscall(SYS_pidfd_send_signal,pidfd,SIGKILL,NULL,0)!=0){
  close(pidfd);return result("SIGNAL_DENIED");
 }
 struct pollfd death={pidfd,POLLIN,0};
 int elapsed=poll(&death,1,2500);
 int exited=elapsed>0&&(death.revents&(POLLIN|POLLHUP));
 close(pidfd);
 if(!exited)return result("SENT_NOT_YET_EXITED");
 struct record fresh={0};uint64_t fresh_start=0;
 if(waitms(end_ms)&&collect_ams(t,uid,&fresh)&&fresh.pid!=original.pid&&
       proc_identity(t,fresh,&fresh_start)&&fresh_start!=start)
    return result("SENT_EXITED_NEW");
 return result("SENT_EXITED");
}