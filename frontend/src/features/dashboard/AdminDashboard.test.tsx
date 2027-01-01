import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AdminDashboard } from './AdminDashboard';
const days=[{day:'Lun',total:100,review:5,blocked:2},{day:'Mar',total:200,review:10,blocked:4},{day:'Mer',total:100,review:5,blocked:2},{day:'Jeu',total:100,review:5,blocked:2},{day:'Ven',total:200,review:10,blocked:4},{day:'Sam',total:200,review:10,blocked:4},{day:'Dim',total:200,review:10,blocked:4}];
describe('Dashboard administrateur',()=>{it('calcule et filtre les indicateurs selon la période simulée',async()=>{
 render(<MemoryRouter><AdminDashboard daily={days}/></MemoryRouter>);
 expect(screen.getByRole('heading',{name:'Vue d’ensemble'})).toBeInTheDocument();
 expect(screen.getByRole('heading',{name:/Flux des décisions/})).toBeInTheDocument();
 expect(screen.getByText(/tous les chiffres sont fictifs/)).toBeInTheDocument();
 expect(screen.getByText('Comparaison indisponible')).toBeInTheDocument();
 await userEvent.click(screen.getByRole('button',{name:'3 jours'}));
 expect(screen.getByRole('button',{name:'3 jours'})).toHaveAttribute('aria-pressed','true');
 expect(screen.getByText('+50 %')).toBeInTheDocument();
 expect(screen.getByText(/3 jours simulés précédents/)).toBeInTheDocument();
 expect(screen.queryByText('Comparaison indisponible')).not.toBeInTheDocument();
 expect(screen.getByRole('link',{name:/Voir les transactions/})).toHaveAttribute('href','/transactions');
})});
