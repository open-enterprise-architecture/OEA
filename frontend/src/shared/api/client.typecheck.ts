// Type test of the client (D4 of fe-typed-api-client): checked by `vue-tsc`, never imported and never called. Every
// `@ts-expect-error` line must fail to compile; an unused one is error TS2578, so the check fails if the client
// stops checking the contract.
import type { Language } from '../../i18n'
import { api, type ContractLocale } from './client'

export async function typeCheckOfTheClient(): Promise<void> {
  const client = api()

  // positive: one call per method
  await client.get('/solutions/{id}', { path: { id: 'a' } })
  await client.get('/solutions')
  await client.post('/solutions', { body: { name: 'n' } })
  await client.put('/plateaus/{id}', { path: { id: 'a' }, body: { name: 'n' }, version: 1 })
  await client.delete('/me/second-factors/{credentialId}', { path: { credentialId: 'a' } })
  await client.get('/catalogs/{id}/query', { path: { id: 'a' }, query: { page: 1, filter: ['a'], joinMode: { j: 'rows' } } })
  await client.raw('get', '/solutions')

  // the contract's locales and the languages of the app are the same four values
  const language: Language = 'de'
  const locale: ContractLocale = language
  const backToLanguage: Language = locale
  void backToLanguage
  await client.get('/i18n/{locale}', { path: { locale } })
  // @ts-expect-error a locale outside the contract
  await client.get('/i18n/{locale}', { path: { locale: 'pt' } })
  // @ts-expect-error a plain string is not a locale of the contract
  await client.get('/i18n/{locale}', { path: { locale: 'de' as string } })

  // @ts-expect-error unknown path
  await client.get('/no-such-path')
  // @ts-expect-error the path has no such method
  await client.delete('/solutions')
  // @ts-expect-error missing path parameter
  await client.get('/solutions/{id}')
  // @ts-expect-error missing path parameter in the options
  await client.get('/solutions/{id}', {})
  // @ts-expect-error misspelled path parameter
  await client.get('/solutions/{id}', { path: { ident: 'a' } })
  // @ts-expect-error misspelled query parameter
  await client.get('/catalogs/{id}/query', { path: { id: 'a' }, query: { pge: 1 } })
  // @ts-expect-error body of the wrong schema
  await client.post('/solutions', { body: { title: 'n' } })
  // @ts-expect-error missing body
  await client.post('/solutions')
  // @ts-expect-error body on an operation without a request body
  await client.get('/solutions', { body: { name: 'n' } })
  // @ts-expect-error a path without a path parameter takes none
  await client.get('/solutions', { path: { id: 'a' } })
  // @ts-expect-error raw checks the method of the path as well
  await client.raw('delete', '/solutions')
}
