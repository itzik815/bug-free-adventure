# קורא pth בלי torch ובלי להריץ קוד מתוכו (רק הסוגים שמותרים כאן)
# python3 convert.py 0.5 sr.bin realesr-general-x4v3.pth realesr-general-wdn-x4v3.pth
import zipfile,pickle,numpy as np,collections,sys,json
def load(f):
    z=zipfile.ZipFile(f); pk=[n for n in z.namelist() if n.endswith('data.pkl')][0]; root=pk[:-8]
    T={'FloatStorage':'<f4','HalfStorage':'<f2'}
    def rebuild(st,off,size,stride,*a):
        assert list(stride)==[int(np.prod(size[i+1:])) for i in range(len(size))]
        return st[off:off+int(np.prod(size))].reshape(size)
    class U(pickle.Unpickler):
        def find_class(s,m,n):
            if n=='_rebuild_tensor_v2': return rebuild
            if n=='OrderedDict': return collections.OrderedDict
            if m=='torch' and n in T: return T[n]
            raise ValueError((m,n))
        def persistent_load(s,p): return np.frombuffer(z.read(root+'data/'+p[2]),p[1])
    d=U(z.open(pk)).load(); return d.get('params',d)
a,b=load(sys.argv[3]),load(sys.argv[4])
print(len(a),[(k,v.shape) for k,v in list(a.items())[:4]],list(a.items())[-1][1].shape)
out=[]; keep=float(sys.argv[1])
for k in a:
    v=a[k].astype('f4')*keep+b[k].astype('f4')*(1-keep)   # ערבוב עוצמת הניקוי, כמו בפרויקט המקורי
    if v.ndim==4: v=v.transpose(2,3,1,0)
    out.append(v.ravel())
x=np.concatenate(out); print(x.size,abs(x).max()); x.astype('<f2').tofile(sys.argv[2])
