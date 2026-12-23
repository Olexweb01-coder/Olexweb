import sys
def load(p):
    d={}
    for l in open(p):
        k,*v=l.rsplit(' ',4); d[k]=list(map(float,v))
    return d
w=load(sys.argv[1]); a=load(sys.argv[2]); tol=float(sys.argv[3]) if len(sys.argv)>3 else 1.5
skip=('aside.sb',)
w={k:v for k,v in w.items() if not any(s in k for s in skip)}
miss=[k for k in w if k not in a and not any(s in k for s in skip) and w[k][2]>0]
extra=[k for k in a if k not in w and not any(s in k for s in skip)]
print('only on website:',len(miss)); [print('  ',k) for k in miss[:25]]
print('only in app:',len(extra)); [print('  ',k) for k in extra[:25]]
n=0
for k in w:
    if k in a and w[k][2]>0:
        d=[a[k][i]-w[k][i] for i in range(4)]
        if max(map(abs,d))>tol:
            n+=1
            if n<=60: print('%-110s web %s app %s'%(k[-110:],' '.join('%.0f'%x for x in w[k]),' '.join('%.0f'%x for x in a[k])))
print('different:',n,'of',sum(1 for k in w if k in a))
