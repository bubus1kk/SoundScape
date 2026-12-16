import { HttpError, select, rpc, isSafeExternalUrl, sha256 } from './core.ts';
import { invalidProviderResponse } from './provider_errors.ts';
import { audiusList, audiusMetadata, audiusOperationLimits, checkAudiusStream, withAudiusProbe } from './audius.ts';
import type { AudiusTrack } from './audius.ts';
import type { RequestContext } from './observability.ts';
import { candidateRelevance } from './ai_query.ts';
import type { MusicContext } from './ai_query.ts';
import { completeMusicMatch, intentRelevance, type MusicIntent } from './music_intent.ts';
export type Track = {id:string;title:string;artist:string;durationMs:number;availability:'IN_APP'|'EXTERNAL_ONLY';provider?:string;genres?:string[];moods?:string[];stop?:number;reserveEligible?:boolean};
export async function trackViews(ids:string[],request:GenerationSearch,ctx?:RequestContext,deadline?:AbortSignal,
  requireComplete?:ReadonlySet<string>):Promise<Track[]> {
 if(!ids.length)return [];
 if(request.intent?.instrumentalOnly) {
   const confirmed = new Set(await generationIds(request,ctx,ids));
   ids=ids.filter(id=>confirmed.has(id));
   if(!ids.length)return [];
 }
 const rows=await select('tracks','select=id,title,duration_ms,track_artists(credit_order,artists(name)),'+
  'track_genres(genre_id,genres(name)),track_moods(mood_id,moods(name)),'+
  'track_sources(provider,can_stream,external_url,verified_at)&id=in.('+ids.join(',')+')',null,true,ctx,deadline) as GenerationRow[];
 const now=Date.now();
 return rows.flatMap(t=>{
  if(!matchesGenerationFacets(t,request))return [];
  const stream=t.track_sources.find(source=>confirmedAudiusStream(source,now));
  const source=stream??(!request.onlyInApp?t.track_sources.find(externalCatalogSource):undefined);
  if(!source)return [];
  const artist=t.track_artists.sort((a,b)=>a.credit_order-b.credit_order)
   .map(credit=>credit.artists?.name).filter(Boolean).join(', ')||'Unknown artist';
  const genres=t.track_genres.flatMap(link=>link.genres?[link.genres.name]:[]);
  const moods=t.track_moods.flatMap(link=>link.moods?[link.moods.name]:[]);
  if(request.intent&&intentRelevance(request.intent,{title:t.title,artist,genres,moods})<0)return [];
  if(request.intent&&requireComplete?.has(t.id)&&!completeMusicMatch(request.intent,{genres,moods}))return [];
  return [{id:t.id,title:t.title,artist,durationMs:t.duration_ms,availability:stream?'IN_APP':'EXTERNAL_ONLY',
    provider:source.provider,genres,moods}];
 });
}
/** A valid empty Audius list is different from a malformed upstream envelope. */
export function parseAudiusSearchResponse(payload: unknown, ctx?: RequestContext): AudiusTrack[] {
  if (!payload || typeof payload !== 'object' || !('data' in payload) || !Array.isArray(payload.data))
    throw invalidProviderResponse('AUDIUS', 'search', ctx);
  return payload.data.flatMap(raw => {
    const result = audiusMetadata(raw);
    return 'track' in result && !result.restricted ? [result.track] : [];
  });
}

type SearchFilters = { genreIds: number[]; moodIds: number[]; onlyInApp: boolean };
const remoteSearchLimit = 60;

const providerErrors = ['RATE_LIMITED', 'PROVIDER_UNAVAILABLE', 'PROVIDER_ERROR', 'PROVIDER_INVALID_RESPONSE'];
type VerificationBudget = { remaining:number; parallel:number; attempted:Set<string>; rateLimited:boolean; failure?:HttpError };
const newVerificationBudget = (ctx?:RequestContext):VerificationBudget => {
  const {updates,parallel}=audiusOperationLimits(ctx);
  return {remaining:updates,parallel,attempted:new Set(),rateLimited:false};
};

// A positive verdict is reusable for selection. Playback still resolves a new stream.
export function confirmedAudiusStream(source: Pick<GenerationSource, 'provider'|'can_stream'|'verified_at'>, now = Date.now()) {
  return source.provider === 'AUDIUS' && source.can_stream && source.verified_at !== null &&
    Date.parse(source.verified_at) <= now;
}

async function facetNames(table: 'genres' | 'moods', ids: number[], ctx?: RequestContext, deadline?:AbortSignal): Promise<string[]> {
  if (!ids.length) return [];
  const rows = await select(table, 'select=name&id=in.(' + ids.join(',') + ')', null, true, ctx,deadline);
  return rows.map(row => row.name);
}

async function liveTrackIds(query: string, filters: SearchFilters, ctx?: RequestContext, budget?: AbortSignal,
  checks = newVerificationBudget(ctx), intent?:MusicIntent, needed=Infinity, seen?:ReadonlySet<string>): Promise<string[]> {
  const timeout = AbortSignal.timeout(21000);
  const deadline = budget ? AbortSignal.any([timeout,budget]) : timeout;
  const [genres, moods] = await Promise.all([
    facetNames('genres', filters.genreIds, ctx,deadline), facetNames('moods', filters.moodIds, ctx,deadline),
  ]);
  if ((filters.genreIds.length && !genres.length) || (filters.moodIds.length && !moods.length)) return [];
  const params: Record<string, string | string[]> = { query, limit: String(remoteSearchLimit) };
  if (genres.length) params.genre = genres;
  if (moods.length) params.mood = moods;
  const rows = await audiusList('/search', params, ctx,deadline);
  const candidates = new Map<string, { track: AudiusTrack; restricted: boolean; score:number }>();
  const matches = (names: string[], name?: string) =>
    !names.length || names.some(value => value.toLowerCase() === name?.toLowerCase());
  for (const raw of rows.slice(0, remoteSearchLimit)) {
    const item = audiusMetadata(raw);
    if (!('track' in item) || !matches(genres,item.track.genre) || !matches(moods,item.track.mood)) continue;
    let score=0;
    if (intent) {
      if (intent.instrumentalOnly || (filters.onlyInApp && item.restricted) || checks.attempted.has(item.track.id)) continue;
      const evidence = {...item.track,genres:item.track.genre?[item.track.genre]:[],moods:item.track.mood?[item.track.mood]:[]};
      score=intentRelevance(intent,evidence);
      if (score<0 || (!score&&!genres.length&&!moods.length)) continue;
      if (intent.activityFits&&!completeMusicMatch(intent,evidence)) continue;
    }
    candidates.set(item.track.id,{...item,score});
  }
  if (!candidates.size) return [];

  const old = await select('track_sources',
    'select=provider_track_id,track_id,can_stream,verified_at&provider=eq.AUDIUS&provider_track_id=in.(' +
    [...candidates.keys()].join(',') + ')', null, true, ctx,deadline);
  const existing = new Map(old.map(source => [source.provider_track_id, source]));
  const result = new Set<string>();
  const pending: { track: AudiusTrack; restricted: boolean }[] = [];
  for (const item of [...candidates.values()].sort((a,b)=>b.score-a.score)) {
    const source = existing.get(item.track.id);
    if(source && seen?.has(source.track_id))continue;
    if (!item.restricted && source && confirmedAudiusStream({ ...source, provider: 'AUDIUS' })) {
      result.add(source.track_id);
    } else if (item.restricted && source?.can_stream === false && source.verified_at) {
      result.add(source.track_id);
    } else {
      pending.push(item);
    }
  }

  let upstreamFailure: HttpError | undefined;
  for (let offset = 0; offset < pending.length && result.size<needed && checks.remaining && !deadline.aborted;) {
    const next = pending.slice(offset,offset+Math.min(checks.parallel,checks.remaining,needed-result.size));
    offset+=next.length;
    checks.remaining-=next.length;
    const batch = await Promise.all(next.map(async ({ track, restricted }) => {
      checks.attempted.add(track.id);
      const source = existing.get(track.id);
      try {
        return await withAudiusProbe(track.id,async()=>{
          const stream = await checkAudiusStream(track, restricted, ctx, deadline);
          if ('url' in stream || stream.reason === 'restricted') {
            const imported=await rpc('edge_import_audius_batch',{
              p_items:[{...track,canStream:'url' in stream}],
            },ctx,deadline);
            return intent&&filters.onlyInApp&&!('url' in stream)?null:imported[0].id as string;
          }
          if (source && stream.reason === 'missing_stream')
            await rpc('edge_mark_streamable', { p_track: source.track_id, p_provider_id: track.id, p_allowed: null }, ctx,deadline);
          return null;
        },ctx,deadline);
      } catch (error) {
        if (!(error instanceof HttpError) || !providerErrors.includes(error.code)) throw error;
        if (!upstreamFailure || error.status === 429) upstreamFailure = error;
        return null;
      }
    }));
    for (const id of batch) if(id!==null&&!seen?.has(id))result.add(id);
    if (upstreamFailure?.status === 429) {
      checks.rateLimited=true;
      checks.failure=upstreamFailure;
      break;
    }
  }
  if (!result.size && upstreamFailure) throw upstreamFailure;
  return [...result];
}

type SnapshotPage = { expiresAt:string; slots:(Track|null)[]; stale:{track_id:string;provider_track_id:string}[] };

/** Null slots keep page offsets stable when a source is no longer verified. */
export async function searchCatalog(
  query: string, filters: SearchFilters, offset: number, limit: number, ctx?: RequestContext, refreshFrom=offset,
): Promise<(Track|null)[]> {
  const hash = await sha256(JSON.stringify([
    2, query, [...filters.genreIds].sort(), [...filters.moodIds].sort(), filters.onlyInApp,
  ]));
  const page = { p_hash: hash, p_offset: offset, p_limit: limit,
    p_refresh_from:refreshFrom };
  const checks=newVerificationBudget(ctx);
  const deadline=AbortSignal.timeout(21000);
  async function readPage(items:Track[]|null=null):Promise<SnapshotPage|null>{
    const result=await rpc('edge_catalog_search_slots',{...page,p_items:items,p_probe_limit:0},ctx);
    if(result!==null&&(typeof result?.expiresAt!=='string'||!Array.isArray(result?.slots)||!Array.isArray(result?.stale)))
      throw new HttpError(502,'DATABASE_RESPONSE_INVALID','Invalid catalog page');
    return result;
  }
  const cached = await readPage();
  if(cached)return cached.slots;
  let liveIds: string[] = [];
  let upstreamFailure: HttpError | undefined;
  try { liveIds = await liveTrackIds(query, filters, ctx,deadline,checks); }
  catch (error) {
    if (!(error instanceof HttpError) || !providerErrors.includes(error.code)) throw error;
    upstreamFailure = error;
  }
  const tracks = await rpc('edge_search_catalog', {
    p_query: query, p_genres: filters.genreIds, p_moods: filters.moodIds,
    p_only_in_app: filters.onlyInApp, p_live_ids: liveIds, p_offset: 0, p_limit: 1051,
  }, ctx);
  if (!Array.isArray(tracks)) throw new HttpError(502, 'DATABASE_RESPONSE_INVALID', 'Invalid catalog result');
  if (!tracks.length && upstreamFailure) throw upstreamFailure;
  const persisted = await readPage(tracks);
  if (!persisted) throw new HttpError(502, 'DATABASE_RESPONSE_INVALID', 'Missing catalog page');
  return persisted.slots;
}

type GenerationSource = {
  provider: string; can_stream: boolean; external_url: string | null; verified_at: string | null;
  provider_track_id?: string;
};
type GenerationRow = {
  id: string; title: string; duration_ms: number; isrc?:string|null;
  track_artists: { credit_order: number; artists: { name: string } | null }[];
  track_genres: { genre_id: number; genres: { name: string } | null }[];
  track_moods: { mood_id: number; moods: { name: string } | null }[];
  track_sources: GenerationSource[];
  playlist_tracks: { position: number; playlists: (MusicContext & {
    is_editorial: boolean; visibility: string; published_at: string | null;
    playlist_genres: { genres: { name: string } | null }[];
  }) | null }[];
};
export type GenerationSearch = {
  prompt: string; genre: string; mood: string; context: readonly MusicContext[];
  pinnedStops?: ReadonlyMap<string,number>;
  pinnedTrackIds: readonly string[]; onlyInApp: boolean; genreIds: number[]; moodIds: number[];
  intent?: MusicIntent;
  deadline?: AbortSignal;
};

function matchesGenerationFacets(row:GenerationRow,request:GenerationSearch){
  return (!request.genreIds.length||row.track_genres.some(link=>request.genreIds.includes(link.genre_id))) &&
    (!request.moodIds.length||row.track_moods.some(link=>request.moodIds.includes(link.mood_id)));
}

export function verifiedExternalSource(source: GenerationSource): boolean {
  if (source.provider === 'AUDIUS') return isSafeExternalUrl(source.external_url);
  if (!source.external_url) return false;
  try {
    const url = new URL(source.external_url);
    if (url.protocol !== 'https:' || url.username || url.password || url.port || url.pathname === '/') return false;
    return source.provider === 'APPLE_MUSIC' && url.hostname === 'music.apple.com' ||
      source.provider === 'BANDCAMP' && /^[a-z0-9-]+\.bandcamp\.com$/.test(url.hostname);
  } catch {
    return false;
  }
}

export function externalCatalogSource(source:GenerationSource) {
  return Boolean(source.verified_at) && !(source.provider==='AUDIUS'&&source.can_stream) && verifiedExternalSource(source);
}

const generationFields = [
  'id,title,duration_ms,isrc', 'track_artists(credit_order,artists(name))',
  'track_genres(genre_id,genres(name))', 'track_moods(mood_id,moods(name))',
  'track_sources(provider,provider_track_id,can_stream,external_url,verified_at)',
  'playlist_tracks(position,playlists(title,description,is_editorial,visibility,published_at,playlist_genres(genres(name))))',
].join(',');

async function generationIds(request:GenerationSearch,ctx?:RequestContext,verifyIds:string[]|null=null):Promise<string[]> {
  const intent=request.intent!;
  const labels=(names:string[])=>[...new Set(names.map(name=>name.trim().toLowerCase()))];
  const rows=await rpc('edge_generation_candidates',{
    p_genres:labels([...intent.genres,...(intent.requiredGenres??[]),...(intent.activityFits??[]).flatMap(group=>group.genres)]),
    p_moods:labels([...intent.moods,...(intent.activityFits??[]).flatMap(group=>group.moods)]),
    p_excluded:labels(intent.excludedGenres),
    p_genre_ids:request.genreIds,p_mood_ids:request.moodIds,p_kind:intent.kind,
    p_target:intent.target.toLowerCase(),p_context_titles:labels(request.context.map(stop=>stop.title)),
    p_pinned:request.pinnedTrackIds.slice(0,240),p_limit:240,p_only_in_app:request.onlyInApp,
    p_instrumental:intent.instrumentalOnly===true,p_verify_ids:verifyIds,
  },ctx,request.deadline);
  if (!Array.isArray(rows)) throw new HttpError(502,'DATABASE_RESPONSE_INVALID','Invalid generation candidate result');
  return [...new Set<string>(rows.map(row=>row.id))];
}

/** Rank verified catalog tracks, including Audius imports, by availability and context. */
export async function findGenerationCandidates(
  request: GenerationSearch, count: number, ctx?: RequestContext, read = select, requested=count,
): Promise<Track[]> {
  const relevance = candidateRelevance(request.prompt, request);
  const pinned = new Set(request.pinnedTrackIds);
  const hasFilters = request.genreIds.length > 0 || request.moodIds.length > 0;
  const filtersOnly = hasFilters && !request.prompt && !request.genre && !request.mood && !request.context.length;
  type Ranked = { track: Track; score: number; position: number; tie:number; recording:string };
  const ranked: Ranked[] = [];
  const checks=newVerificationBudget(ctx);
  const pageSize = 100;
  let after = '';
  const stats={raw:0,duplicates:0,facets:0,source:0,irrelevant:0,live:0};
  const seen=new Set<string>();
  const stops=request.context.map(stop=>stop.title.toLowerCase().trim());
  const intent=request.intent;
  const semanticIds=intent?await generationIds(request,ctx):undefined;
  stats.raw=semanticIds?.length??0;

  async function collect(input?:string[]) {
   let offset=0;
   while (!input||offset<input.length) {
    const ids=input?.slice(offset,offset+pageSize);
    const rows: GenerationRow[] = await read('tracks',
      `select=${generationFields}&order=id.asc&limit=${pageSize}` +
        '&playlist_tracks.playlists.is_editorial=eq.true&playlist_tracks.playlists.visibility=eq.PUBLIC' +
        '&playlist_tracks.playlists.published_at=not.is.null' +
        (ids ? '&id=in.('+ids.join(',')+')' : '') + (after ? '&id=gt.' + encodeURIComponent(after) : ''),
      null, true, ctx,request.deadline);
    for (const row of rows) {
      if (seen.has(row.id)) { stats.duplicates++; continue; }
      seen.add(row.id);
      if (!matchesGenerationFacets(row,request)) { stats.facets++; continue; }
      const sources = row.track_sources.filter(source => source.verified_at);
      const stream = sources.find(source => confirmedAudiusStream(source));
      const external = !request.onlyInApp ? sources.find(externalCatalogSource) : undefined;
      const source = stream ?? external;
      if (!source) { stats.source++; continue; }
      const artist = row.track_artists.sort((a, b) => a.credit_order - b.credit_order)
        .map(credit => credit.artists?.name).filter(Boolean).join(', ');
      let stop=request.pinnedStops?.get(row.id)??(pinned.has(row.id)?1:undefined);
      let editorial = 0;
      let position = Number.MAX_SAFE_INTEGER;
      for (const link of row.playlist_tracks) {
        const playlist = link.playlists;
        if (!playlist?.is_editorial || playlist.visibility !== 'PUBLIC' || !playlist.published_at) continue;
        const index=stops.indexOf(playlist.title.split(':',1)[0].trim().toLowerCase());
        if(index>=0 && (!stop||index+1<stop))stop=index+1;
        const score = relevance.editorial(playlist,
          playlist.playlist_genres.flatMap(link => link.genres ? [link.genres.name] : []));
        if (score > editorial || (score > 0 && score === editorial && link.position < position)) {
          editorial = score;
          position = link.position;
        }
      }
      const genres = row.track_genres.flatMap(link => link.genres ? [link.genres.name] : []);
      const moods = row.track_moods.flatMap(link => link.moods ? [link.moods.name] : []);
      const evidence = {title:row.title,artist,genres,moods};
      const musical = request.intent ? intentRelevance(request.intent,evidence) : relevance.track(evidence);
      const score = (intent ? musical * 10 : musical) + editorial + (pinned.has(row.id) ? 20 : 0);
      const constrained=hasFilters||!!intent?.requiredGenres?.length;
      const instrumentalOnly=intent?.instrumentalOnly&&!intent.genres.length&&!intent.moods.length&&!stops.length;
      if (musical<0 || (!score && !filtersOnly && !(intent&&constrained) && !instrumentalOnly)) {
        stats.irrelevant++; continue;
      }
      // Partial matches can be judged by the model but never pad its selection.
      const reserveEligible=!!intent && (musical>0 || !!stop || !!instrumentalOnly || constrained) &&
        completeMusicMatch(intent,evidence);
      // Only equally ranked catalog matches vary across requests. No user history or profile.
      const recording=row.isrc?.trim().toUpperCase()||row.id;
      const candidate: Ranked = { score, position, recording, tie:intent?Math.random():0, track: {
        ...(intent?{stop,reserveEligible}:{}),
        id: row.id, title: row.title, artist: artist || 'Unknown artist', durationMs: row.duration_ms,
        availability: stream ? 'IN_APP' : 'EXTERNAL_ONLY', provider: source.provider, genres, moods,
      } };
      ranked.push(candidate);
    }
    if(input)offset+=pageSize;
    else if(rows.length<pageSize)break;
    else after=rows[rows.length-1].id;
   }
  }
  await collect(semanticIds);
  const compare = (a: Ranked,b: Ranked) => Number(!!b.track.reserveEligible)-Number(!!a.track.reserveEligible) ||
    (intent ? b.score-a.score : 0) ||
    Number(b.track.availability === 'IN_APP') - Number(a.track.availability === 'IN_APP') ||
    b.score-a.score || a.position-b.position || a.tie-b.tie || a.track.id.localeCompare(b.track.id);
  const deficit=()=>requested-new Set(ranked.filter(item=>!intent||item.track.reserveEligible)
    .map(item=>item.recording)).size;
  if (deficit()>0) {
    const timeout=AbortSignal.timeout(4500);
    const deadline=request.deadline?AbortSignal.any([timeout,request.deadline]):timeout;
    // A live import cannot provide a reviewed instrumental confirmation.
    if (intent&&!intent.instrumentalOnly&&deficit()>0&&!checks.rateLimited&&!deadline.aborted) {
      const terms=intent.target?[intent.target]:intent.requiredGenres?.length?intent.requiredGenres:
        [request.genre,intent.activityFits?.[0].genres[0],...intent.genres].filter((term):term is string=>!!term);
      if(!terms.length)terms.push(...[request.mood,...intent.moods].filter(Boolean));
      // Preserve v11's alternate search within the same probe budget and clock.
      try {
        for(const query of [...new Set(terms)].slice(0,2)){
          if(!checks.remaining||checks.rateLimited||deadline.aborted||deficit()<=0)break;
          const ids=await liveTrackIds(query,request,ctx,deadline,checks,intent,deficit(),seen);
          const additions=[...new Set(ids)].filter(id=>!seen.has(id));
          stats.duplicates+=ids.length-additions.length;
          stats.live+=additions.length;
          await collect(additions);
        }
      } catch(error) {
        if (!(error instanceof HttpError)||!ranked.length||(!providerErrors.includes(error.code)&&!deadline.aborted))throw error;
      }
    }
    if(!ranked.length&&checks.failure)throw checks.failure;
    if(!ranked.length&&deadline.aborted)throw new HttpError(503,'PROVIDER_UNAVAILABLE','Verification timed out');
  }
  const recordings=new Map<string,Track>();
  for(const item of ranked.sort(compare)){
    if(recordings.has(item.recording))stats.duplicates++;
    else recordings.set(item.recording,item.track);
  }
  if(ctx)console.log(JSON.stringify({event:'generation_catalog',requestId:ctx.requestId,...stats,eligible:recordings.size}));
  return [...recordings.values()].slice(0,count);
}
// MusicBrainz is metadata-only: an MBID alone never constitutes a stream/external playable link.
export async function musicBrainzRecording(query:string):Promise<{id:string;title:string}[]> {
 const ua=Deno.env.get('MUSICBRAINZ_USER_AGENT');
 if(!ua)return []; // do not send anonymous User-Agent
 const u=new URL('https://musicbrainz.org/ws/2/recording/');u.searchParams.set('query',query);u.searchParams.set('fmt','json');u.searchParams.set('limit','5');
 const r=await fetch(u,{headers:{'user-agent':ua,accept:'application/json'},signal:AbortSignal.timeout(6000)}).catch(()=>null);
 if(!r?.ok)return [];
 const j=await r.json().catch(()=>({}));return (Array.isArray(j.recordings)?j.recordings:[]).filter((x:any)=>typeof x.id==='string'&&typeof x.title==='string').map((x:any)=>({id:x.id,title:x.title}));
}
