// Installed only at the entry point of a disposable Edge worker.
// It substitutes provider HTTP like catalog_handlers_test.ts. All application and SQL logic stays active.
export function installNetworkDataCloseFixtures() {
  const database = new URL(Deno.env.get('SUPABASE_URL') ?? '');
  if (!['kong', 'supabase_kong_ss-network-data-close'].includes(database.hostname) ||
      !['8000', ''].includes(database.port) || database.protocol !== 'http:') {
    throw new Error('The CLOSE provider fixture requires its isolated Docker gateway');
  }
  const realFetch = globalThis.fetch;
  globalThis.fetch = async (input, init) => {
    const url = new URL(input instanceof Request ? input.url : String(input));
    if (url.origin === database.origin) return await realFetch(input, {...init, redirect: 'error'});
    if (url.hostname === 'ngw.devices.sberbank.ru') {
      return Response.json({access_token: 'network-data-close-fixture'});
    }
    if (url.hostname === 'api.audius.co') return Response.json({data: []});
    if (url.hostname !== 'api.giga.chat') throw new Error('Unexpected outbound origin in the CLOSE fixture');
    const payload = JSON.parse(String(init?.body));
    if (payload.response_format?.type !== 'json_schema' || payload.response_format.strict !== true) {
      throw new Error('Expected constrained GigaChat request');
    }
    const request = JSON.parse(payload.messages[1].content);
    if (request.vocabulary) {
      const kind = ['PLACE', 'JOURNEY'].includes(request.mode) ? request.mode : 'MOOD';
      return completion({kind, genres: [], moods: [], requiredGenres: [], excludedGenres: [], target: ''});
    }
    if (request.prompt?.includes('invalid result')) return completion({title: 42, items: ['invalid']});
    if (!request.candidates.every((candidate: {index: number; id?: string}, offset: number) =>
      candidate.index === offset + 1 && candidate.id === undefined)) throw new Error('Invalid candidate indexes');
    return completion({title: 'Closure Fixture Mix', description: 'Synthetic preview', items: [2, 1]});
  };
}

function completion(value: unknown) {
  return Response.json({choices: [{finish_reason: 'stop', message: {content: JSON.stringify(value)}}]});
}

export function markNetworkDataCloseFixture(handler: {fetch: (request: Request) => Promise<Response>}) {
  return {fetch: async (request: Request) => {
    const response = await handler.fetch(request);
    const headers = new Headers(response.headers);
    headers.set('x-close-provider-fixture', 'network-data-close');
    return new Response(response.body, {status: response.status, headers});
  }};
}
