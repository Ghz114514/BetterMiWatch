#include "scope_parse.h"
struct span{const char *p;size_t n;};
static size_t len(const char *s){size_t n=0;while(s[n])n++;return n;}
static int same(const char *a,const char *b,size_t n){for(size_t i=0;i<n;i++)if(a[i]!=b[i])return 0;return 1;}
static int eq(struct span s,const char *q){size_t n=len(q);return s.n==n&&same(s.p,q,n);}
static int starts(struct span s,const char *q){size_t n=len(q);return s.n>=n&&same(s.p,q,n);}
static int take(struct span *s,const char *q){size_t n=len(q);if(!starts(*s,q))return 0;s->p+=n;s->n-=n;return 1;}
static int ws(char c){return c==' '||c=='\t'||c=='\r';}
static struct span trim(struct span s){while(s.n&&ws(*s.p)){s.p++;s.n--;}while(s.n&&ws(s.p[s.n-1]))s.n--;return s;}
static int nextline(const char **p,struct span *s){if(!**p)return 0;const char *q=*p;while(*q&&*q!='\n')q++;s->p=*p;s->n=(size_t)(q-*p);if(s->n&&s->p[s->n-1]=='\r')s->n--;*p=*q?q+1:q;return 1;}
static int digits(struct span *s,uint64_t *v){uint64_t x=0;size_t n=0;while(s->n&&*s->p>='0'&&*s->p<='9'){unsigned d=(unsigned)(*s->p-'0');if(x>(UINT64_MAX-d)/10)return 0;x=x*10+d;s->p++;s->n--;n++;}if(!n)return 0;*v=x;return 1;}
static int uint32(struct span *s,unsigned *v){uint64_t x;if(!digits(s,&x)||x>UINT32_MAX)return 0;*v=(unsigned)x;return 1;}
static struct span token(struct span *s,char end){struct span r={s->p,0};while(s->n&&*s->p!=end){r.n++;s->n--;s->p++;}return r;}
static int hex(char c){return(c>='0'&&c<='9')||(c>='a'&&c<='f')||(c>='A'&&c<='F');}
static int validpkg(struct span s){if(!s.n||s.n>200)return 0;for(size_t i=0;i<s.n;i++){char c=s.p[i];if(!((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='.'||c=='_'))return 0;}return 1;}
const char *target_pkg(enum target t){return t==TARGET_SETTINGS?"com.xiaomi.miwear.settings":t==TARGET_HOME?"com.xiaomi.miwear.home":"";}
int target_uid_ok(enum target t,unsigned uid){return t==TARGET_SETTINGS?uid==1000:t==TARGET_HOME&&uid>=10000&&uid<100000;}
int pm_uid(const char *text,enum target t,unsigned *uid,int unique){
 if(!text||!uid||!*target_pkg(t))return 0;struct span row;const char *p=text;unsigned found=0,u=0,count=0;
 while(nextline(&p,&row)){row=trim(row);if(!row.n)continue;if(!take(&row,"package:"))return 0;
  struct span pkg=token(&row,' ');unsigned current;
  if(!validpkg(pkg)||!take(&row," uid:")||!uint32(&row,&current)||row.n)return 0;
  if(eq(pkg,target_pkg(t))){found++;u=current;}}
 if(found!=1||!target_uid_ok(t,u))return 0;
 if(unique){p=text;while(nextline(&p,&row)){row=trim(row);if(!row.n)continue;take(&row,"package:");token(&row,' ');take(&row," uid:");unsigned v;if(!uint32(&row,&v))return 0;if(v==u)count++;}if(count!=1)return 0;}
 *uid=u;return 1;
}
struct entry{int match,pers,users,packages,pids,valid;unsigned pid,uid;char hash[17];};
static int header(struct span row,enum target t,struct entry *e){
 e->match=e->users=e->packages=e->pids=0;e->valid=1;e->pers=0;
 if(!take(&row,"  *APP* UID ")){if(!take(&row,"  *PERS* UID "))return 0;e->pers=1;}
 if(!uint32(&row,&e->uid)||!take(&row," ProcessRecord{"))return 0;
 struct span hash=token(&row,' ');if(!hash.n||hash.n>16||!take(&row," "))return 0;
 for(size_t i=0;i<hash.n;i++){if(!hex(hash.p[i]))return 0;e->hash[i]=hash.p[i];}e->hash[hash.n]=0;
 if(!uint32(&row,&e->pid)||!take(&row,":"))return 0;
 struct span name=token(&row,'/');if(!name.n||name.n>260||!take(&row,"/"))return 0;
 struct span fmt=token(&row,'}');if(!fmt.n||!take(&row,"}")||row.n)return 0;
 if(!eq(name,target_pkg(t)))return 1;
 e->match=1;
 if(t==TARGET_SETTINGS){if(!eq(fmt,"1000"))e->valid=0;}
 else{unsigned app;if(!take(&fmt,"u0a")||!uint32(&fmt,&app)||fmt.n||app>89999||app+10000!=e->uid)e->valid=0;}
 if(e->pers||!target_uid_ok(t,e->uid)||e->pid<2||e->pid>4194304)e->valid=0;
 return 1;
}
static int finish_entry(struct entry *e,unsigned uid,struct record *out,int *count){
 if(!e->match)return 1;(*count)++;
 if(*count!=1||!e->valid||e->uid!=uid||e->users!=1||e->packages!=1||e->pids!=1)return 0;
 out->pid=e->pid;out->uid=e->uid;
 for(size_t i=0;i<17;i++){out->token[i]=e->hash[i];if(!e->hash[i])break;}
 return 1;
}
int ams_record(const char *text,enum target t,unsigned uid,struct record *out){
 if(!text||!out||!target_uid_ok(t,uid))return 0;
 const char *p=text;struct span row;int section=0,seen=0,count=0;
 struct entry e={0};
 while(nextline(&p,&row)){
  if(eq(row,"  All known processes:")){if(seen++)return 0;section=1;continue;}
  if(!section)continue;
  if(starts(row,"  *APP*")||starts(row,"  *PERS*")){if(!finish_entry(&e,uid,out,&count)||!header(row,t,&e))return 0;continue;}
  if(row.n&&!starts(row,"    ")&&trim(row).n){if(!finish_entry(&e,uid,out,&count))return 0;e.match=0;section=0;continue;}
  if(!e.match)continue;
  struct span v=trim(row);unsigned n;
  if(starts(v,"user #")){e.users++;if(!take(&v,"user #0 uid=")||!uint32(&v,&n)||n!=uid||!starts(v," gids={"))e.valid=0;}
  else if(take(&v,"packageList={")){e.packages++;struct span pkg=token(&v,'}');if(!eq(pkg,target_pkg(t))||!take(&v,"}")||v.n)e.valid=0;}
  else if(take(&v,"pid=")){e.pids++;if(!uint32(&v,&n)||n!=e.pid||v.n)e.valid=0;}
 }
 return finish_entry(&e,uid,out,&count)&&seen==1&&count==1;
}
int same_record(struct record a,struct record b){return a.pid==b.pid&&a.uid==b.uid&&eq((struct span){a.token,len(a.token)},b.token);}
int proc_cmdline(const char *buf,size_t size,enum target t){
 size_t n=len(target_pkg(t));if(!n||size<=n||!same(buf,target_pkg(t),n))return 0;
 for(size_t i=n;i<size;i++)if(buf[i])return 0;return 1;
}
static int one_number(struct span v,unsigned expected){v=trim(v);unsigned n;return uint32(&v,&n)&&n==expected&&v.n==0;}
int proc_status(const char *text,unsigned pid,unsigned uid){
 const char *p=text;struct span row;int u=0,pi=0,tg=0,st=0;
 while(nextline(&p,&row)){
  if(take(&row,"Uid:")){if(++u!=1)return 0;for(int i=0;i<4;i++){row=trim(row);unsigned n;if(!uint32(&row,&n)||n!=uid)return 0;}if(trim(row).n)return 0;}
  else if(take(&row,"Pid:")){if(++pi!=1||!one_number(row,pid))return 0;}
  else if(take(&row,"Tgid:")){if(++tg!=1||!one_number(row,pid))return 0;}
  else if(take(&row,"State:")){row=trim(row);if(++st!=1||!row.n||*row.p=='Z'||*row.p=='X'||*row.p=='x')return 0;}
 }
 return u==1&&pi==1&&tg==1&&st==1;
}
int proc_start(const char *text,unsigned pid,uint64_t *start){
 struct span s={text,len(text)};unsigned found;
 if(!uint32(&s,&found)||found!=pid||!take(&s," ("))return 0;
 size_t end=s.n;while(end&&s.p[end-1]!=')')end--;
 if(!end||end>=s.n||s.p[end]!=' ')return 0;
 s.p+=end+1;s.n-=end+1;
 for(int i=0;i<=19;i++){
  s=trim(s);struct span v=token(&s,' ');if(!v.n)return 0;
  if(i==0&&(v.n!=1||*v.p=='Z'||*v.p=='X'||*v.p=='x'))return 0;
  if(i==19)return digits(&v,start)&&v.n==0&&*start!=0;
 }
 return 0;
}
static int manager_component(struct span s){return eq(s,"com.ghzzz.bmw.m/com.ghzzz.bmw.m.ManagerActivity")||eq(s,"com.ghzzz.bmw.m/.ManagerActivity");}
static int object_prefix(struct span *s,const char *prefix){if(!take(s,prefix))return 0;struct span h=token(s,' ');if(!h.n||h.n>16)return 0;for(size_t i=0;i<h.n;i++)if(!hex(h.p[i]))return 0;return take(s," u0 ");}
int focus_manager(const char *text){
 const char *p=text;struct span r;int focus=0,app=0;
 while(nextline(&p,&r)){r=trim(r);
  if(take(&r,"mCurrentFocus=")){if(++focus!=1||!object_prefix(&r,"Window{"))return 0;struct span comp=token(&r,'}');if(!manager_component(comp)||!take(&r,"}")||r.n)return 0;}
  else if(take(&r,"mFocusedApp=")){if(++app!=1||!object_prefix(&r,"ActivityRecord{"))return 0;struct span comp=token(&r,' ');unsigned id;if(!manager_component(comp)||!take(&r," t")||!uint32(&r,&id)||!take(&r,"}")||r.n)return 0;}
 }
 return focus==1&&app==1;
}
int power_awake(const char *text){const char *p=text;struct span r;int c=0;while(nextline(&p,&r)){r=trim(r);if(take(&r,"mWakefulness=")){if(++c!=1||!eq(r,"Awake"))return 0;}}return c==1;}
int keyguard_clear(const char *text){const char *p=text;struct span r;int a=0,b=0,c=0;while(nextline(&p,&r)){r=trim(r);if(take(&r,"mKeyguardShowing=")){if(++a!=1||!eq(r,"false"))return 0;}else if(take(&r,"mAodShowing=")){if(++b!=1||!eq(r,"false"))return 0;}else if(take(&r,"mKeyguardGoingAway=")){if(++c!=1||!eq(r,"false"))return 0;}}return a==1&&b==1&&c==1;}
int can_send(int committed,int foreground,int same,int proc_valid,int pidfd_valid,int old_alive,int input_open){
 return committed&&foreground&&same&&proc_valid&&pidfd_valid&&old_alive&&input_open;
}