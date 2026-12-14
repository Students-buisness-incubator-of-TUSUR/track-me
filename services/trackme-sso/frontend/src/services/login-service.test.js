import axios from '../csrf-axios-interceptor';
import { LoginAPI } from './login-service';

jest.mock('../csrf-axios-interceptor', () => ({ get: jest.fn() }));

test('loads the public organization catalog through the configured SSO base path', async () => {
  const api = new LoginAPI();
  api.basePath = '/sso';
  const response = { data: [{ id: 'org-id', name: 'University' }] };
  axios.get.mockResolvedValue(response);
  expect(await api.availableOrganizations()).toBe(response);
  expect(axios.get).toHaveBeenCalledWith('/sso/api/v1/organizations/available', { withCredentials: true });
});
