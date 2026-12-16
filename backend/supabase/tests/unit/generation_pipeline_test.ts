import assert from 'node:assert/strict';
import generator from '../../functions/v1-generate-playlist/index.ts';

const id = (n: number) => 'abcd1234-0000-4000-8000-' + String(n).padStart(12, '0');
const sequence = (n: number) => Array.from({length:n}, (_,i)=>i+1);
const places = [{id:id(101),title:'Берлин'}, {id:id(102),title:'Париж'}];
const json = Response.json.bind(Response);
const completion = (data: unknown) => json({choices:[{finish_reason:'stop',message:{content:JSON.stringify(data)}}]});

type Mode = 'QUICK'|'ADVANCED'|'PLACE'|'JOURNEY';
type Facets={genre:string;mood:string};
type Options = {
  mode:Mode; count:number; prompt:string; fresh:number; stale?:number; unsafe?:number;
  picks?:number[]; quota?:string; onlyInApp?:boolean; live?:number; failure?:number|'timeout';
  lost?:number; confirmed?:number[]; cancel?:boolean; audiusLimit?:boolean; linked?:boolean;
  blocked?:number; duplicate?:boolean; revoked?:number; weak?:number; sameRecording?:boolean;
  catalog?:Facets[]; interpretation?:{genres:string[];moods:string[]}; changedMood?:number;
  emptyFirst?:boolean; emptySearch?:boolean;
};

// Exercise the real handler, parsing, quota, catalog, model and final reread. No network permissions.
async function exercise(options: Options) {
  const {mode, count, prompt, fresh, stale=0, unsafe=0, live=0} = options;
  const total=fresh+stale+unsafe;
  const env: Record<string,string> = {SUPABASE_URL:'https://fixture.invalid',
    SUPABASE_PUBLISHABLE_KEY:'fixture', SUPABASE_SECRET_KEY:'fixture', GIGACHAT_AUTH_KEY:'fixture'};
  const original = {fetch, get:Deno.env.get, log:console.log, error:console.error};
  const calls = {raw:total, reserve:0, release:0, oauth:0, intent:0, search:0, probes:0, candidates:0, verify:0};
  const logs:string[]=[];
  const now=new Date().toISOString();
  const expired=new Date(Date.now()-365*86400000).toISOString();
  const verified=new Set(sequence(fresh));
  const facets=(n:number)=>options.catalog?.[n-1]??{genre:'Jazz',mood:n===options.weak?'Angry':'Peaceful'};
  const vocabulary=(key:keyof Facets)=>[...new Set(sequence(total).map(n=>facets(n)[key]))]
    .map((name,index)=>({id:index+1,name}));
  const metadata=(n:number)=>({id:'test'+n,title:'Fixture '+n,user:{name:'Fixture artist '+n},
    duration:90,...facets(n),permalink:'/fixture/test'+n});
  function row(n:number) {
    const source={provider:'AUDIUS',provider_track_id:'test'+n,track_id:id(n),
      can_stream:n<=fresh+stale||n>total,verified_at:verified.has(n)?now:expired,external_url:'https://invalid.example/'};
    return {id:id(n), title:metadata(n).title,duration_ms:90000,
      isrc:options.sameRecording&&n<=2?'USZZZ2600001':null,
      track_artists:[{credit_order:1,artists:{name:metadata(n).user.name}}],
      track_genres:[{genre_id:1,genres:{name:facets(n).genre}}],
      track_moods:[{mood_id:1,moods:{name:facets(n).mood}}],
      playlist_tracks:options.linked?[{position:n,playlists:{title:places[n%2].title+': fixture',
        is_editorial:true,visibility:'PUBLIC',published_at:now,playlist_genres:[]}}]:[],track_sources:[source]};
  }
  const controller = new AbortController();
  const seen:string[]=[];
  let selections=0;
  const stops=places.map((place,i)=>({kind:'PLACE',id:place.id,position:i+1}));
  const request = new Request('https://fixture.invalid/generate',{method:'POST',signal:controller.signal,
    headers:{apikey:'fixture',authorization:'Bearer test.'+btoa(JSON.stringify({session_id:id(90)}))+'.test',
      'content-type':'application/json'},
    body:JSON.stringify({mode,count,prompt,onlyInApp:options.onlyInApp??false,
      ...mode==='PLACE'?{placeId:places[0].id}:mode==='JOURNEY'?{stops}:mode==='ADVANCED'?{genreIds:[1],moodIds:[1]}:{}})});
  Deno.env.get = name => env[name];
  console.log=console.error=(line)=>logs.push(String(line));
  globalThis.fetch=async (input,init)=>{
    const u=new URL(String(input));
    const path=u.pathname.split('/').pop();
    const body=typeof init?.body==='string'?JSON.parse(init.body):{};
    if(u.hostname==='ngw.devices.sberbank.ru'){calls.oauth++;return json({access_token:'fixture'});}
    if(u.hostname==='api.giga.chat'){
      const data=JSON.parse(body.messages[1].content);
      if(data.vocabulary){
        calls.intent++;
        if(options.cancel)controller.abort();
        if(options.failure==='timeout')throw new DOMException('timeout','TimeoutError');
        if(options.failure)return new Response(null,{status:options.failure,headers:{'retry-after':'32'}});
        return completion({kind:mode==='PLACE'||mode==='JOURNEY'?mode:'MOOD',target:'',
          genres:['Jazz'],moods:['Peaceful'],requiredGenres:[],excludedGenres:[],...options.interpretation});
      }
      calls.candidates=data.candidates.length;
      selections++;
      if(options.emptyFirst&&selections===1)return completion({title:'Fixture',description:'',items:[]});
      for(const candidate of data.candidates)seen.push(candidate.title);
      assert.deepEqual(data.context.map((p:{title:string})=>p.title),
        places.slice(0,mode==='PLACE'?1:mode==='JOURNEY'?2:0).map(p=>p.title));
      return completion({title:'Fixture',description:'',items:options.picks??sequence(Math.min(3,calls.candidates))});
    }
    if(u.hostname==='api.audius.co'){
      if(path==='search'){
        calls.search++;
        if(options.emptySearch&&calls.search===1)return json({data:[]});
        if(options.audiusLimit)return new Response(null,{status:429,headers:{'retry-after':'18'}});
        const data=sequence(live).map(n=>metadata(total+n));
        if(options.duplicate)data.unshift(metadata(1));
        return json({data:[{...metadata(600),genre:'Metal',mood:'Angry'},
          {...metadata(601),is_streamable:false},...data,...data]});
      }
      if(path==='stream'){
        calls.probes++;
        if(u.pathname.endsWith('/test'+options.blocked+'/stream'))return new Response(null,{status:404});
        return new Response('ID3abcdefghijk',{headers:{'content-type':'audio/mpeg'}});
      }
      return json({data:metadata(Number(path!.slice(4)))});
    }
    assert.equal(u.hostname,'fixture.invalid');
    switch(path){
      case 'user':return json({id:id(99)});
      case 'edge_verify_session':case 'edge_audius_lease':return json(true);
      case 'edge_audius_reserve':return json({configured:true,allowed:true});
      case 'edge_reserve_quota':
        calls.reserve++;
        return json(options.quota?{allowed:false,reason:options.quota,retryAfter:42}:{allowed:true,leaseId:id(89)});
      case 'edge_release_generation':calls.release++;return json(true);
      case 'places':return json([...places].reverse().filter(p=>u.searchParams.get('id')!.includes(p.id)));
      case 'genres':return json(options.catalog?vocabulary('genre'):[{id:1,name:'Jazz'}]);
      case 'moods':return json(options.catalog?vocabulary('mood'):[{id:1,name:'Peaceful'}]);
      case 'edge_generation_track_ids': // Same fixture can be run on the original handler.
      case 'edge_generation_candidates':return json(sequence(total)
        .filter(n=>!options.catalog||body.p_genres.includes(facets(n).genre.toLowerCase())||
          body.p_moods.includes(facets(n).mood.toLowerCase()))
        .filter(n=>!body.p_instrumental||options.confirmed?.includes(n)&&(!body.p_verify_ids||n!==options.revoked))
        .map(n=>({id:id(n)})));
      case 'tracks':{
        const final=!u.searchParams.get('select')!.includes('playlist_tracks');
        const ids=u.searchParams.get('id')!;
        const numbers=sequence(total+live).filter(n=>ids.includes(id(n)));
        if(final)calls.verify=numbers.length;
        return json(numbers.filter(n=>!final||n!==options.lost).map(n=>{
          const record=row(n);
          if(final&&n===options.changedMood)record.track_moods[0].moods.name='Angry';
          return record;
        }));
      }
      case 'track_sources':{
        if(options.duplicate&&u.searchParams.get('provider_track_id')?.startsWith('in.'))return json(row(1).track_sources);
        const n=sequence(total).find(n=>u.searchParams.get('track_id')?.includes(id(n)));
        return json(n?row(n).track_sources:[]);
      }
      case 'edge_mark_streamable':verified.add(Number(body.p_provider_id.slice(4)));return json(true);
      case 'edge_import_audius_batch':return json(body.p_items.map((t:{id:string})=>{
        const n=Number(t.id.slice(4));verified.add(n);return {id:id(n)};
      }));
      default:throw new Error('Unexpected request');
    }
  };
  try {
    const response=await generator.fetch(request);
    const result=await response.json();
    assert.ok(!logs.some(line=>line.includes(prompt)||line.includes('fixture')));
    return {calls,result,status:response.status,retry:response.headers.get('retry-after'),seen,selections};
  } finally {
    globalThis.fetch=original.fetch;
    Deno.env.get=original.get;
    console.log=original.log;
    console.error=original.error;
  }
}

for(const mode of ['QUICK','ADVANCED','PLACE','JOURNEY'] as const)for(const count of [10,20]){
  Deno.test(mode+' '+count+' year-old positive verdicts need no new probes',async()=>{
    const {calls,result,status}=await exercise({mode,count,prompt:count===10?'Спокойный джаз':'Calm jazz',
      fresh:0,stale:count,unsafe:2});
    assert.equal(status,200);
    assert.equal(result.items.length,count);
    assert.deepEqual(result.items.map((item:{position:number})=>item.position),sequence(count));
    assert.equal(new Set(result.items.map((item:{trackId:string})=>item.trackId)).size,count);
    assert.deepEqual(result.warnings,[]);
    assert.deepEqual(calls,{raw:count+2,reserve:1,release:1,oauth:1,intent:1,search:0,probes:0,candidates:count,verify:count});
  });
}

const quick: Options={mode:'QUICK',prompt:'Calm jazz',count:10,fresh:10};

const group=(count:number,genre:string,mood:string)=>sequence(count).map(()=>({genre,mood}));
const outdoor:Options={
  ...quick,prompt:'музыка для работы на свежем воздухе',picks:[1,2,3,4],fresh:16,
  interpretation:{genres:['Ambient'],moods:['Peaceful']},
  catalog:[...group(4,'Ambient','Peaceful'),...group(3,'Lo-Fi','Easygoing'),
    ...group(3,'Downtempo','Upbeat'),...group(3,'Metal','Peaceful'),...group(3,'Ambient','Angry')],
};

for(const prompt of [outdoor.prompt,'Music for working outdoors']) {
  Deno.test('QUICK activity and setting retrieve compatible pairs beyond a narrow model guess: '+prompt,async()=>{
    const {calls,result,seen}=await exercise({...outdoor,prompt});
    assert.equal(result.items.length,10);
    assert.deepEqual(new Set(seen),new Set(sequence(10).map(n=>'Fixture '+n)));
    assert.deepEqual(new Set(result.items.map((item:{trackId:string})=>item.trackId)),new Set(sequence(10).map(id)));
    assert.equal(calls.search+calls.probes,0);
    assert.equal(calls.intent,1);
  });
}

Deno.test('QUICK desk focus, explicit requests and negation do not get outdoor additions',async()=>{
  for(const [prompt,count] of [
    ['Музыка для учёбы за столом',7],['Reading outdoors',7],['После работы на природе',4],
    ['work out outside',4],['Спокойная музыка для работы на улице',4],['Ambient for working outside',4],
    ['Только эмбиент для работы на воздухе',4],['Для работы в саду без Lo-Fi',4],
  ] as const){
    const {result}=await exercise({...outdoor,prompt});
    assert.deepEqual(new Set(result.items.map((item:{trackId:string})=>item.trackId)),new Set(sequence(count).map(id)),prompt);
    assert.ok(result.warnings.length);
  }
});

Deno.test('QUICK named genre and mood outrank broad model suggestions for automatic additions',async()=>{
  const interpretation={genres:['Downtempo','Ambient','Lo-Fi'],moods:['Upbeat','Peaceful','Easygoing']};
  for(const prompt of ['Спокойный эмбиент для работы на улице','Calm ambient for work outside']){
    const {result}=await exercise({...outdoor,prompt,interpretation});
    assert.deepEqual(new Set(result.items.map((item:{trackId:string})=>item.trackId)),new Set(sequence(4).map(id)));
    assert.match(result.warnings[0],/4 из 10/);
  }
});

Deno.test('QUICK does not cross unrelated activity groups or keep a changed mood after selection',async()=>{
  const {result}=await exercise({...outdoor,changedMood:6,
    catalog:[...outdoor.catalog!.slice(0,7),...group(9,'Ambient','Upbeat')]});
  assert.deepEqual(new Set(result.items.map((item:{trackId:string})=>item.trackId)),new Set([1,2,3,4,5,7].map(id)));
  assert.match(result.warnings[0],/6 из 10/);
});

Deno.test('QUICK work without vocals requires verified instrumentals even for strong activity matches',async()=>{
  const prompt=outdoor.prompt+' без вокала';
  const {calls,seen,result}=await exercise({...outdoor,prompt,picks:[1,2],confirmed:[5,9]});
  assert.deepEqual(seen.sort(),['Fixture 5','Fixture 9']);
  assert.equal(calls.search+calls.probes,0);
  assert.match(result.warnings[0],/без вокала.*2 из 10/);
  const none=await exercise({...outdoor,prompt,confirmed:[]});
  assert.equal(none.result.error.code,'NO_VERIFIED_INSTRUMENTALS');
  assert.equal(none.calls.candidates+none.calls.search,0);
});

Deno.test('QUICK only probes compatible Audius pairs even when labels are new to Supabase',async()=>{
  const {calls,result,seen}=await exercise({...outdoor,onlyInApp:true,fresh:4,stale:3,live:9,
    catalog:[...group(4,'Ambient','Peaceful'),...group(3,'Ambient','Angry'),
      ...group(3,'Metal','Peaceful'),...group(3,'LoFi','Easygoing'),...group(3,'Downtempo','Upbeat')]});
  assert.equal(calls.search,1);
  assert.equal(calls.probes,6);
  assert.equal(result.items.length,10);
  assert.deepEqual(new Set(seen),new Set([...sequence(4),...sequence(6).map(n=>n+10)].map(n=>'Fixture '+n)));
});

Deno.test('one bounded Audius search after filtering many unusable IDs, shared probe cap and no restricted tracks',async()=>{
  const {calls,result}=await exercise({...quick,onlyInApp:true,fresh:4,unsafe:25,stale:2,live:30});
  assert.equal(calls.search,1);
  assert.equal(calls.probes,4);
  assert.equal(result.items.length,10);
  assert.ok(result.items.every((item:{availability:string})=>item.availability==='IN_APP'));
  const partial=await exercise({...quick,onlyInApp:true,fresh:1,unsafe:25,live:30});
  assert.equal(partial.calls.probes,6);
  assert.equal(partial.result.items.length,7);
  assert.match(partial.result.warnings[0],/7 из 10/);
});

Deno.test('instrumental confirmation is required before selection and after it, never inferred',async()=>{
  for(const prompt of ['Энергичный инструментал без слов','Без вокала','Jazz without vocals','Instrumental only']){
    const strict=await exercise({...quick,prompt,confirmed:[3,7],live:20});
    assert.deepEqual(strict.seen.sort(),['Fixture 3','Fixture 7']);
    assert.equal(strict.calls.search,0);
    assert.equal(strict.result.items.length,2);
    assert.match(strict.result.warnings[0],/без вокала.*2 из 10/);
  }
  const empty=await exercise({...quick,prompt:'No vocals',confirmed:[]});
  assert.equal(empty.status,422);
  assert.equal(empty.result.error.code,'NO_VERIFIED_INSTRUMENTALS');
  assert.equal(empty.calls.candidates,0);
  const revoked=await exercise({...quick,prompt:'Без слов',confirmed:[1,2],revoked:1});
  assert.deepEqual(revoked.result.items.map((item:{trackId:string})=>item.trackId),[id(2)]);
  const soft=await exercise({...quick,prompt:'Предпочитаю инструментальную музыку'});
  assert.equal(soft.result.items.length,10);
});

Deno.test('one missing slot skips known track and probes the next hit after a missing stream',async()=>{
  const {calls,result}=await exercise({...quick,onlyInApp:true,fresh:9,duplicate:true,blocked:10,live:2});
  assert.equal(calls.probes,2);
  assert.equal(result.items.length,10);
  assert.ok(result.items.some((item:{trackId:string})=>item.trackId===id(11)));
});

Deno.test('partial mood match is not used as automatic reserve',async()=>{
  const {calls,result}=await exercise({...quick,weak:10});
  assert.equal(calls.search,1);
  assert.equal(result.items.length,9);
  assert.match(result.warnings[0],/9 из 10/);
});

Deno.test('duplicate ISRC and weak matches do not displace full matches',async()=>{
  const {seen,result}=await exercise({...quick,sameRecording:true,fresh:12,weak:12});
  assert.equal(result.items.length,10);
  assert.equal(seen.length,10);
  assert.equal(seen.includes('Fixture 12'),false);
  assert.notEqual(seen.includes('Fixture 1'),seen.includes('Fixture 2'));
});

Deno.test('different equal-score pools across repeated requests, no additional provider searches',async()=>{
  const cohorts=new Set<string>();
  const random=Math.random;
  try {
    for(const direction of [1,-1]){
      let n=0;
      Math.random=()=>0.5+direction*(++n)/1000;
      const {result,calls}=await exercise({...quick,fresh:40});
      assert.equal(calls.search+calls.probes,0);
      assert.equal(result.items.length,10);
      for(const item of result.items)cohorts.add(item.trackId);
    }
  }finally{Math.random=random;}
  assert.equal(cohorts.size,20);
});

Deno.test('stale selection replaced only by confirmed reserve, no calls beyond requested count',async()=>{
  const {calls,result}=await exercise({...quick,fresh:11,picks:sequence(10),lost:1});
  assert.equal(calls.verify,11);
  assert.equal(calls.search+calls.probes,0);
  assert.equal(result.items.length,10);
  assert.ok(!result.items.some((item:{trackId:string})=>item.trackId===id(1)));
  assert.deepEqual(result.warnings,[]);
});

Deno.test('linked editorial recordings follow the submitted route even with reversed model order',async()=>{
  const {result}=await exercise({...quick,mode:'JOURNEY',linked:true,picks:[10,9,8,7,6,5,4,3,2,1]});
  assert.deepEqual(result.items.map((item:{trackId:string})=>Number(item.trackId.slice(-1))%2),
    [0,0,0,0,0,1,1,1,1,1]);
});

Deno.test('v11 alternate search and empty selection recovery share the original limits',async()=>{
  const {result,calls,selections}=await exercise({...outdoor,fresh:4,live:6,emptySearch:true,emptyFirst:true,onlyInApp:true});
  assert.equal(result.items.length,10);
  assert.equal(calls.search,2);
  assert.equal(calls.probes,6);
  assert.equal(selections,2);
  assert.equal(calls.reserve,1);
  assert.equal(calls.oauth,1);
  assert.equal(calls.intent,1);
  const limited=await exercise({...outdoor,fresh:4,audiusLimit:true});
  assert.equal(limited.calls.search,1);
  assert.equal(limited.result.items.length,4);
});

Deno.test('invalid or duplicate model index fails closed and releases the lease',async()=>{
  for(const picks of [[1,1],[11],[0],[]]){
    const {status,result,calls,selections}=await exercise({...quick,picks});
    assert.equal(selections,picks.length?1:2);
    assert.equal(status,502);
    assert.equal(result.error.code,'AI_INVALID_RESULT');
    assert.equal(calls.verify,0);
    assert.equal(calls.release,1);
  }
});

Deno.test('user/global/concurrency 429 before OAuth; provider 429, timeout and cancellation release once',async()=>{
  for(const quota of ['USER_LIMIT','GLOBAL_LIMIT','CONCURRENT_LIMIT']){
    const {status,retry,calls}=await exercise({...quick,quota});
    assert.equal(status,429);
    assert.equal(retry,'42');
    assert.equal(calls.oauth+calls.intent+calls.search+calls.release,0);
  }
  for(const options of [{failure:429},{failure:'timeout'},{cancel:true}] as const){
    const {status,retry,calls}=await exercise({...quick,...options});
    assert.equal(status,'failure' in options&&options.failure===429?429:503);
    if(status===429)assert.equal(retry,'32');
    assert.equal(calls.release,1);
    assert.equal(calls.candidates,0);
  }
  const limited=await exercise({...quick,fresh:0,audiusLimit:true});
  assert.equal(limited.status,429);
  assert.equal(limited.retry,'18');
  assert.equal(limited.calls.search,1);
  assert.equal(limited.calls.release,1);
});
