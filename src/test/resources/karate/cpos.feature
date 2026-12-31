Feature: CPOS microservice API and admin RBAC verification

  Background:
    * url baseUrl

  Scenario: Unauthenticated CPOS calls fail and admin occupancy/finance guard residents
    * configure headers = null
    Given path '/api/v1/cpos/finance/portfolio-summary'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/api/v1/cpos/finance/portfolio-summary'
    And param tenantId = '00000000-0000-0000-0000-000000000001'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 403

    Given path '/api/v1/cpos/finance/portfolio-summary'
    And param tenantId = '00000000-0000-0000-0000-000000000001'
    And header Authorization = 'Bearer ' + adminToken
    When method GET
    Then status 200

    Given path '/api/v1/cpos/occupancy/community', '00000000-0000-0000-0000-000000000001', 'summary'
    And header Authorization = 'Bearer ' + adminToken
    When method GET
    Then status 200
