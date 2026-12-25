import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
const mock=vi.hoisted(()=>({request:vi.fn()}));
vi.mock('@/api/client',()=>({apiRequest:mock.request}));
import { RealInvestigationPage } from './RealInvestigationPage';
function page(){return <MemoryRouter initialEntries={['/investigation/tx-1']}><Routes><Route path="/investigation/:transactionId" element={<RealInvestigationPage/>}/></Routes></MemoryRouter>;}
describe('Investigation reliée aux services',()=>{
 beforeEach(()=>{mock.request.mockReset();});
 it('affiche la transaction et son évaluation renvoyées par les services',async()=>{
  mock.request.mockImplementation((path:string)=>Promise.resolve(path.startsWith('/transactions/') ? {id:'tx-1',transNum:'REF-1',amount:42,status:'EN_REVUE'} : {transactionId:'tx-1',decision:'REVUE',reason:'MODELE_INCERTAIN'}));
  render(page()); expect(await screen.findByText('REF-1')).toBeInTheDocument(); expect(await screen.findByText('MODELE_INCERTAIN')).toBeInTheDocument();
  expect(mock.request).toHaveBeenCalledWith('/risk/assessments/tx-1');
 });
 it('signale les services indisponibles sans données inventées',async()=>{
  mock.request.mockRejectedValue(new Error('offline')); render(page());
  expect(await screen.findByRole('alert')).toHaveTextContent('Impossible de charger cette transaction');
  expect(await screen.findByText('Évaluation indisponible ou non encore produite.')).toBeInTheDocument();
 });
 it('rejette une évaluation ne correspondant pas à la transaction',async()=>{
  mock.request.mockImplementation((path:string)=>Promise.resolve(path.startsWith('/transactions/') ? {id:'tx-1'} : {transactionId:'autre',decision:'BLOQUER'}));
  render(page()); expect(await screen.findByText('Évaluation indisponible ou non encore produite.')).toBeInTheDocument(); expect(screen.queryByText('BLOQUER')).not.toBeInTheDocument();
 });
});
