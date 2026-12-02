import json, secrets, uuid, sys, subprocess, urllib.request, urllib.error, http.cookiejar, os
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
API='http://127.0.0.1:18796/'
# Explicitly restricted to the existing synthetic phase-4 environment.
E=Path(sys.argv[1]); E.mkdir(parents=True, exist_ok=True)
out={'api':API,'checks':[]}
def check(name,actual,expected):
 ok=actual==expected
 out['checks'].append({'name':name,'actual':actual,'expected':expected,'ok':ok})
 if not ok: print('FAIL',name,actual,file=sys.stderr)
def sql(q):
 return subprocess.check_output(['docker','exec','hipatec-fase4-pg','psql','-U','postgres','-d','hipatec_fase4','-v','ON_ERROR_STOP=1','-tAc',q],text=True).strip()
class C:
 def __init__(self): self.op=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
 def req(self,m,path,body=None,csrf=True):
  h={'Content-Type':'application/json'}
  if m!='GET' and csrf: h['X-XSRF-TOKEN']=json.loads(self.op.open(API+'auth/csrf').read())['token']
  r=urllib.request.Request(API+path,data=None if body is None else json.dumps(body).encode(),headers=h,method=m)
  try:
   resp=self.op.open(r,timeout=25); text=resp.read().decode(); return resp.status,json.loads(text) if text else None
  except urllib.error.HTTPError as e: return e.code,None
 def login(self,u): return self.req('POST','auth/login',{'role':u['role'],'email':u['email'],'senha':u['senha']})[0]

def rows(table, where):
 # Hash full rows inside PostgreSQL; never emit account data or credentials.
 return sql(f"SELECT count(*) || ':' || md5(coalesce(string_agg(row_to_json(t)::text, '|' ORDER BY id),'')) FROM (SELECT * FROM {table} WHERE {where}) t")

def run():
 check('PostgreSQL 18 local', sql('SHOW server_version').startswith('18.'), True)
 tag=secrets.token_hex(6); accounts={}; clients={}; ids={}
 for name,role in [('owner','mentoras'),('other','mentoras'),('student1','estudantes'),('student2','estudantes')]:
  u={'email':f'f4-owner-{name}-{tag}@example.test','senha':'TEST-'+secrets.token_urlsafe(20),'role':role,'usuario':f'test{name}{tag}'}
  c=C(); check('cadastro '+name,c.req('POST',role,dict(u,nome='TEST '+name,dataNascimento='2000-01-01'))[0],200)
  table='mentora' if role=='mentoras' else 'estudante'
  uid=int(sql(f"SELECT id FROM {table} WHERE email='{u['email']}'"))
  if role=='mentoras': sql(f'UPDATE mentora SET aprovada=true WHERE id={uid}')
  check('login '+name,c.login(u),200)
  accounts[name]=u;clients[name]=c;ids[name]=uid
 courses={}
 for name in ['owner','other']:
  c=clients[name]
  st,course=c.req('POST','cursos',{'titulo':'TEST exclusão '+name+' '+tag,'descricao':'Fixture de regressão de exclusão transacional','instituicao':'TEST','formato':'Online','requisicaoId':str(uuid.uuid4())})
  check('criar curso '+name,st,201);path=f"cursos/{course['id']}"
  course['publicado']=True
  course['modulos']=[{'titulo':'Módulo '+str(i),'aulas':[{'titulo':'Aula '+str(j),'texto':'Conteúdo sintético para prova de atomicidade.','link':''} for j in range(2)]} for i in range(2)]
  st,course=c.req('PUT',path,course);check('publicar '+name,st,200);courses[name]=course
  for student in ['student1','student2']:
   s=clients[student];check('inscrição '+student+' '+name,s.req('PUT',path+'/inscricao',{})[0],200)
   for module in course['modulos']:
    lesson=module['aulas'][0]['id']
    check('progresso '+student+' '+name+' '+str(lesson),s.req('PUT',path+f'/aulas/{lesson}/conclusao',{'versao':course['versao']})[0],200)
 owner=ids['owner']; other=ids['other']; students=','.join(str(ids[n]) for n in ['student1','student2'])
 profile=int(sql(f'SELECT id FROM perfil WHERE id_mentora={owner}'))
 def scopes(name):
  course=courses[name];cid=course['id']
  modules=','.join(str(m['id']) for m in course['modulos'])
  lessons=','.join(str(a['id']) for m in course['modulos'] for a in m['aulas'])
  return {'curso':f'id={cid}','modulo_curso':f'id IN ({modules})','aula_curso':f'id IN ({lessons})','inscricao_curso':f'curso_id={cid}','progresso_curso':f'aula_id IN ({lessons})'}
 owned=scopes('owner'); preserved=scopes('other')
 target={'mentora':f'id={owner}','perfil':f'id={profile}',**owned}
 other_scopes={'mentora':f'id={other}','estudante':f'id IN ({students})',**preserved}
 before={t:rows(t,w) for t,w in target.items()}
 others={t:rows(t,w) for t,w in other_scopes.items()}
 # Preserve all existing moderation evidence, including rows unrelated to fixtures.
 evidence={t:rows(t,'true') for t in ['denuncia','moderacao','decisao_mentora']}
 for table,expected in [('curso',1),('modulo_curso',2),('aula_curso',4),('inscricao_curso',2),('progresso_curso',4)]:
  check('fixture não vazia '+table,int(before[table].split(':')[0]),expected)
 tomb=f"origem='mentora' AND origem_id={owner}"
 check('sem tombstone inicial',sql(f'SELECT count(*) FROM conta_excluida WHERE {tomb}'),'0')
 # Deferred trigger fails at commit AFTER account deletion and tombstone insertion.
 trigger='test_owner_'+tag
 sql(f"CREATE FUNCTION {trigger}() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.origem='mentora' AND NEW.origem_id={owner} THEN RAISE EXCEPTION 'TEST owner deletion commit rollback'; END IF; RETURN NEW; END $$; CREATE CONSTRAINT TRIGGER {trigger} AFTER INSERT ON conta_excluida DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION {trigger}();")
 payload={'senha':accounts['owner']['senha'],'confirmacao':'EXCLUIR'}
 try:
  check('falha de commit retorna erro',clients['owner'].req('POST','auth/conta/excluir',payload)[0],500)
 finally:
  sql(f'DROP TRIGGER {trigger} ON conta_excluida; DROP FUNCTION {trigger}();')
 for t,w in target.items():check('rollback restaura todas colunas '+t,rows(t,w),before[t])
 check('rollback sem tombstone',sql(f'SELECT count(*) FROM conta_excluida WHERE {tomb}'),'0')
 check('sessão continua após rollback',clients['owner'].req('GET',f"cursos/{courses['owner']['id']}")[0],200)
 fresh=C();check('nova autenticação após rollback',fresh.login(accounts['owner']),200)
 for t,w in other_scopes.items():check('rollback preserva outra dona/estudantes '+t,rows(t,w),others[t])
 for t,h in evidence.items():check('rollback preserva evidência '+t,rows(t,'true'),h)
 check('exclusão confirmada HTTP',clients['owner'].req('POST','auth/conta/excluir',payload)[0],204)
 # SQL absence plus durable tombstone proves deletion; 401 alone never does.
 check('conta removida no SQL',sql(f'SELECT count(*) FROM mentora WHERE id={owner}'),'0')
 check('tombstone único persistido',sql(f'SELECT count(*) FROM conta_excluida WHERE {tomb}'),'1')
 for t,w in owned.items():check('remove vínculos '+t,sql(f'SELECT count(*) FROM {t} WHERE {w}'),'0')
 check('perfil anonimizado estável',sql(f"SELECT count(*) FROM perfil WHERE id={profile} AND id_mentora IS NULL AND id_estudante IS NULL AND usuario='conta-excluida-{profile}' AND biografia IS NULL AND pfp IS NULL AND background IS NULL"),'1')
 for t,w in other_scopes.items():check('exclusão preserva outra dona/estudantes '+t,rows(t,w),others[t])
 for t,h in evidence.items():check('exclusão preserva evidência '+t,rows(t,'true'),h)
 for student in ['student1','student2']:
  s=clients[student]
  check('curso excluído indisponível '+student,s.req('GET',f"cursos/{courses['owner']['id']}")[0],404)
  check('outro curso mantém progresso '+student,s.req('GET',f"cursos/{courses['other']['id']}")[1]['concluidas'],2)
  check('Meu aprendizado remove só curso excluído '+student,[x['id'] for x in s.req('GET','cursos/minhas')[1]],[courses['other']['id']])
 check('sessão anterior revogada',fresh.req('GET','cursos/minhas')[0],401)
 check('nenhuma trigger de falha restante',sql(f"SELECT count(*) FROM pg_trigger WHERE tgname='{trigger}'"),'0')
 out['fixture_ids']={'accounts':ids,'courses':{n:c['id'] for n,c in courses.items()}}

if __name__=='__main__':
 try:run()
 finally:
  (E/'owner-deletion.json').write_text(json.dumps(out,indent=2,ensure_ascii=False))
  print(json.dumps({'checks':len(out['checks']),'passed':sum(x['ok'] for x in out['checks']),'skips':0}))
 if any(not x['ok'] for x in out['checks']):sys.exit(1)
