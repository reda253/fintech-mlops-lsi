import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
const mock = vi.hoisted(() => ({request:vi.fn()}));
vi.mock('@/api/client',()=>({apiRequest:mock.request}));
import { RealUsersPage, RealAuditPage } from './RealAdministration';
import { RealDashboard } from './RealDashboard';
describe('Pages réelles',()=>{
 beforeEach(()=>vi.clearAllMocks());
 it('affiche les comptes fournis par Auth',async()=>{
  mock.request.mockResolvedValue({content:[{id:'1',username:'analyste-test',roles:['ANALYSTE'],enabled:true,createdAt:'2026-01-02'}],page:{totalElements:1,totalPages:1}});
  render(<RealUsersPage/>); expect(await screen.findByText('analyste-test')).toBeInTheDocument(); expect(mock.request).toHaveBeenCalledWith('/auth/users',expect.anything());
 });
 it('crée un compte via Auth sans ajout local fictif',async()=>{
  const user=userEvent.setup(); const response={content:[],page:{totalElements:0,totalPages:1}};
  mock.request.mockImplementation((_path:string,opts?:{method?:string}) => Promise.resolve(opts?.method==='POST' ? {} : response));
  render(<RealUsersPage/>); await screen.findByText('Aucun utilisateur.');
  await user.click(screen.getByRole('button',{name:'Créer un utilisateur'}));
  await user.type(screen.getByLabelText('Nom d’utilisateur'),'alice-test');
  await user.type(screen.getByLabelText('Mot de passe'),'testpassword');
  await user.click(screen.getByRole('button',{name:'Enregistrer'}));
  expect(mock.request).toHaveBeenCalledWith('/auth/users',{method:'POST',body:{username:'alice-test',password:'testpassword',roles:['ANALYSTE']}});
  expect(await screen.findByText('Modification enregistrée par le service Auth.')).toBeInTheDocument();
 });
 it('modifie un compte avec PUT conformément au service Auth',async()=>{
  const user=userEvent.setup(); const row={id:'1',username:'analyste-test',roles:['ANALYSTE'],enabled:true,createdAt:'2026-01-02'};
  mock.request.mockImplementation((_path:string,opts?:{method?:string}) => Promise.resolve(opts?.method==='PUT' ? row : {content:[row],page:{totalElements:1,totalPages:1}}));
  render(<RealUsersPage/>); await screen.findByText('analyste-test');
  await user.click(screen.getByRole('button',{name:'Modifier analyste-test'}));
  await user.click(screen.getByRole('checkbox',{name:'ADMIN'}));
  await user.click(screen.getByRole('button',{name:'Enregistrer'}));
  expect(mock.request).toHaveBeenCalledWith('/auth/users/1',{method:'PUT',body:{roles:['ANALYSTE','ADMIN'],enabled:true}});
 });
 it('ne remplace pas une erreur Audit par un journal fictif',async()=>{
  mock.request.mockRejectedValue(new Error('unavailable')); render(<RealAuditPage/>);
  expect(await screen.findByRole('alert')).toHaveTextContent('Impossible de charger le journal'); expect(screen.queryByText('review.completed')).not.toBeInTheDocument();
 });
 it('affiche les chiffres de Risk et calcule les pourcentages à partir du total',async()=>{
  mock.request.mockResolvedValue({total:10,approved:7,blocked:1,review:2});
  render(<MemoryRouter><RealDashboard/></MemoryRouter>);
  expect(await screen.findByText('Bloquées / total : 10 %')).toBeInTheDocument();
 });
 it('ne simule pas de statistiques quand Risk est indisponible',async()=>{
  mock.request.mockRejectedValue(new Error('unavailable'));render(<MemoryRouter><RealDashboard/></MemoryRouter>);
  expect(await screen.findByRole('alert')).toHaveTextContent('indicateurs Risk sont indisponibles');
 });
});
