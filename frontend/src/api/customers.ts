import { apiRequest } from './client';
import type {
  Customer,
  CustomerDetailResponse,
  CustomerListFilters,
  CustomerListResponse,
} from '@/types/customer';

/**
 * Format brut renvoyé par `customer-service` (`contracts/customer-service.yaml`).
 */
interface BackendCustomerDto {
  id: string;
  firstName: string;
  lastName: string;
  gender: 'F' | 'M';
  dob?: string;
  birthDate?: string;
  job?: string;
  profession?: string;
  street: string;
  city: string;
  state: string;
  zip?: string;
  zipCode?: string;
  cityPop?: number;
  cityPopulation?: number;
  lat?: number;
  latitude?: number;
  long?: number;
  longitude?: number;
  cardLast4: string;
  createdAt: string;
  updatedAt?: string;
}

interface BackendCustomerPageDto {
  content?: BackendCustomerDto[];
  items?: BackendCustomerDto[];
  page?: {
    number: number;
    size: number;
    totalElements: number;
    totalPages: number;
  };
  total?: number;
}

function mapDtoToCustomer(dto: BackendCustomerDto): Customer {
  return {
    id: dto.id,
    firstName: dto.firstName,
    lastName: dto.lastName,
    gender: dto.gender,
    birthDate: dto.dob ?? dto.birthDate ?? '',
    profession: dto.job ?? dto.profession ?? '',
    street: dto.street,
    city: dto.city,
    state: dto.state,
    zipCode: dto.zip ?? dto.zipCode ?? '',
    cityPopulation: dto.cityPop ?? dto.cityPopulation ?? 0,
    latitude: dto.lat ?? dto.latitude ?? 0,
    longitude: dto.long ?? dto.longitude ?? 0,
    cardLast4: dto.cardLast4,
    createdAt: dto.createdAt,
    updatedAt: dto.updatedAt ?? dto.createdAt,
  };
}

export const customersApi = {
  list: async (filters: CustomerListFilters = {}): Promise<CustomerListResponse> => {
    const page1 = filters.page ?? 1;
    const size = filters.pageSize ?? 10;
    const sortBy = filters.sortBy ?? 'createdAt';
    const sortDir = filters.sortDir ?? 'desc';

    const raw = await apiRequest<BackendCustomerPageDto>('/customers', {
      method: 'GET',
      query: {
        name: filters.q || undefined,
        city: filters.city || undefined,
        state: filters.state || undefined,
        cardLast4: filters.cardLast4 || undefined,
        page: Math.max(0, page1 - 1),
        size,
        sort: `${sortBy},${sortDir}`,
      },
    });

    const rows = raw.content ?? raw.items ?? [];
    const total = raw.page?.totalElements ?? raw.total ?? rows.length;

    return {
      items: rows.map(mapDtoToCustomer),
      total,
      page: page1,
      pageSize: size,
    };
  },

  get: async (id: string): Promise<CustomerDetailResponse> => {
    const raw = await apiRequest<BackendCustomerDto | CustomerDetailResponse>(`/customers/${id}`);
    if ('customer' in raw && raw.customer) {
      return raw;
    }
    const customer = mapDtoToCustomer(raw as BackendCustomerDto);
    return {
      customer,
      stats: { total: 0, approved: 0, blocked: 0, inReview: 0 },
      transactions: [],
    };
  },

  create: async (payload: CreateCustomerPayload): Promise<Customer> => {
    const dto = await apiRequest<BackendCustomerDto>('/customers', {
      method: 'POST',
      body: payload,
    });
    return mapDtoToCustomer(dto);
  },

  update: async (id: string, payload: UpdateCustomerPayload): Promise<Customer> => {
    const dto = await apiRequest<BackendCustomerDto>(`/customers/${id}`, {
      method: 'PUT',
      body: payload,
    });
    return mapDtoToCustomer(dto);
  },
};

export interface CreateCustomerPayload {
  firstName: string;
  lastName: string;
  gender: 'F' | 'M';
  /** Date ISO (YYYY-MM-DD) — champ contrat OpenAPI `dob` */
  dob: string;
  /** Profession — champ contrat OpenAPI `job` */
  job: string;
  street: string;
  city: string;
  state: string;
  zip: string;
  cityPop: number;
  lat: number;
  long: number;
  /** 11 à 19 chiffres — jamais stocké (HMAC côté service) */
  cardNumber: string;
}

export type UpdateCustomerPayload = Omit<CreateCustomerPayload, 'cardNumber'>;
