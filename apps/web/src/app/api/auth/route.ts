import { NextResponse } from "next/server";

export const runtime = "nodejs";
export async function POST(request: Request) {
  const region = process.env.COGNITO_REGION;
  const clientId = process.env.COGNITO_CLIENT_ID;
  if (!region || !clientId) return NextResponse.json({ error: "Set COGNITO_REGION and COGNITO_CLIENT_ID in apps/web/.env.local." }, { status: 503 });
  const { email, password } = await request.json() as { email?: string; password?: string };
  if (!email || !password) return NextResponse.json({ error: "Email and password are required." }, { status: 400 });
  const response = await fetch(`https://cognito-idp.${region}.amazonaws.com/`, {
    method: "POST", headers: { "content-type": "application/x-amz-json-1.1", "x-amz-target": "AWSCognitoIdentityProviderService.InitiateAuth" },
    body: JSON.stringify({ AuthFlow: "USER_PASSWORD_AUTH", ClientId: clientId, AuthParameters: { USERNAME: email, PASSWORD: password } }),
    cache: "no-store",
  });
  const result = await response.json() as { AuthenticationResult?: { AccessToken?: string; ExpiresIn?: number }; __type?: string; message?: string; Message?: string };
  if (!response.ok || !result.AuthenticationResult?.AccessToken) return NextResponse.json({ error: result.message ?? result.Message ?? "Cognito sign-in failed." }, { status: 401 });
  return NextResponse.json({ accessToken: result.AuthenticationResult.AccessToken, expiresIn: result.AuthenticationResult.ExpiresIn });
}
