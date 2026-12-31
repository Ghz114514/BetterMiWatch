package com.ghzzz.bmw.m;

/** A verified Home receipt must be subsequent to the actual old-process exit, not merely a request. */
public final class ProjectionReloadEvidence {
    private ProjectionReloadEvidence(){}
    public static boolean matches(long desired,long attempted,int previousPid,long exitedAt,
                                  long received,int newPid,long receivedAt){
        return desired>=0&&desired==attempted&&desired==received&&exitedAt>0&&receivedAt>exitedAt&&
                newPid>0&&(previousPid==0||newPid!=previousPid);
    }
}